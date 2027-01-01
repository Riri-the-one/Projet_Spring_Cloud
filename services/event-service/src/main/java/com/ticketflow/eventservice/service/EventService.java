package com.ticketflow.eventservice.service;

import com.ticketflow.eventservice.dto.EventRequest;
import com.ticketflow.eventservice.entities.Event;
import com.ticketflow.eventservice.entities.CategorieEvenement;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.ArrayList;
import jakarta.persistence.criteria.Predicate;
import com.ticketflow.eventservice.entities.EventStatus;
import com.ticketflow.eventservice.exceptions.EventNotFoundException;
import com.ticketflow.eventservice.repos.EventRepo;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@Service
@Transactional
public class EventService {

    private final EventRepo repo;
    private final EventAudit audit;

    public EventService(EventRepo repo, EventAudit audit) {
        this.repo = repo;
        this.audit = audit;
    }


    public Event create(EventRequest request) {
        return create(request, null, null);
    }

    public Event create(EventRequest request, String ownerIssuer, String ownerSubject) {
        return create(request, ownerIssuer, ownerSubject, null);
    }

    public Event create(EventRequest request, String ownerIssuer, String ownerSubject, String ownerName) {
        Event event = new Event(
                request.title(),
                request.description(),
                request.venue(),
                request.startsAt(),
                request.price(),
                request.capacity(),
                ownerIssuer,
                ownerSubject,
                ownerName
        );

        event.changerCategorie(request.categorie());
        Event saved = repo.save(event);
        if (ownerIssuer != null && ownerSubject != null) {
            audit.record(saved.getId(), "CREATED", ownerIssuer, ownerSubject);
        }
        return saved;
    }


    @Transactional(readOnly = true)
    public Event get(Long id) {
        return repo.findById(id).orElseThrow(() -> new EventNotFoundException(id));
    }
    @Transactional(readOnly = true)
    public Event getPublished(Long id) {
        Event event = get(id);
        if (event.getStatus() != EventStatus.PUBLISHED) {
            throw new EventNotFoundException(id);
        }
        return event;
    }
    /** The public catalog: only PUBLISHED events, optionally filtered by venue. */
    @Transactional(readOnly = true)
    public List<Event> listPublished(String venue) {
        if (venue == null || venue.isBlank()) {
            return repo.findByStatusOrderByStartsAtAsc(EventStatus.PUBLISHED);
        }
        return repo.findByStatusAndVenueIgnoreCaseOrderByStartsAtAsc(EventStatus.PUBLISHED, venue.trim());
    }
    @Transactional(readOnly = true)
    public Page<Event> searchPublished(String venue, String keyword, Instant from, Instant to,
                                       BigDecimal minPrice, BigDecimal maxPrice, CategorieEvenement categorie,
                                       int page, int size) {
        var pageable = PageRequest.of(page, size, Sort.by("startsAt", "id"));
        return repo.findAll((root, query, cb) -> {
            List<Predicate> filters = new ArrayList<>();
            filters.add(cb.equal(root.get("status"), EventStatus.PUBLISHED));
            if (venue != null && !venue.isBlank())
                filters.add(cb.equal(cb.lower(root.get("venue")), venue.trim().toLowerCase(java.util.Locale.ROOT)));
            if (keyword != null && !keyword.isBlank())
                filters.add(cb.gt(cb.locate(cb.lower(root.get("title")), keyword.trim().toLowerCase(java.util.Locale.ROOT)), 0));
            if (from != null) filters.add(cb.greaterThanOrEqualTo(root.<Instant>get("startsAt"), from));
            if (to != null) filters.add(cb.lessThan(root.<Instant>get("startsAt"), to));
            if (minPrice != null) filters.add(cb.greaterThanOrEqualTo(root.<BigDecimal>get("price"), minPrice));
            if (maxPrice != null) filters.add(cb.lessThanOrEqualTo(root.<BigDecimal>get("price"), maxPrice));
            if (categorie != null) filters.add(cb.equal(root.get("categorie"), categorie));
            return cb.and(filters.toArray(Predicate[]::new));
        }, pageable);
    }
    @Transactional(readOnly = true)
    public List<Event> listOwnedEvents(String issuer, String subject) {
        if (issuer == null || issuer.isBlank() || subject == null || subject.isBlank()) {
            throw new AccessDeniedException("Identité du propriétaire manquante.");
        }

        return repo.findByOwnerIssuerAndOwnerSubjectOrderByStartsAtAscIdAsc(issuer, subject);
    }
    /** Every event, whatever its owner and status: administrators only. */
    @Transactional(readOnly = true)
    public List<Event> listAll() {
        return repo.findAll(Sort.by("startsAt", "id"));
    }
    private Event getManageableEvent(Long id, String issuer, String subject, boolean admin) {
        Event event = get(id);

        boolean owner = issuer != null && subject != null
                && issuer.equals(event.getOwnerIssuer())
                && subject.equals(event.getOwnerSubject());

        if (!admin && !owner) {
            throw new AccessDeniedException("Vous ne pouvez pas gérer cet événement.");
        }

        return event;
    }
    public Event update(Long id, EventRequest request, String issuer, String subject, boolean admin) {
        Event event = getManageableEvent(id, issuer, subject, admin);

        event.update(
                request.title(),
                request.description(),
                request.venue(),
                request.startsAt(),
                request.price(),
                request.capacity()
        );

        event.changerCategorie(request.categorie());

        return event;
    }


    public Event publish(Long id, String issuer, String subject, boolean admin) {
        Event event = getManageableEvent(id, issuer, subject, admin);
        event.publish();
        if (issuer != null && subject != null) audit.record(id, "PUBLISHED", issuer, subject);
        return event;
    }

    public Event close(Long id, String issuer, String subject, boolean admin) {
        Event event = getManageableEvent(id, issuer, subject, admin);
        event.close();
        if (issuer != null && subject != null) audit.record(id, "CLOSED", issuer, subject);
        return event;
    }
}
