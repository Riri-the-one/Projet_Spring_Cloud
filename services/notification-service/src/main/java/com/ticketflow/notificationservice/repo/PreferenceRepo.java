package com.ticketflow.notificationservice.repo;
import com.ticketflow.notificationservice.domain.NotificationPreference;
import org.springframework.data.jpa.repository.JpaRepository;
public interface PreferenceRepo extends JpaRepository<NotificationPreference,Long>{}
