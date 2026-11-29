package com.ticketflow.ticketservice.repo;
import com.ticketflow.ticketservice.domain.TicketBatch;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface TicketBatchRepo extends JpaRepository<TicketBatch, Long> {
    boolean existsByMessageId(UUID messageId);
}
