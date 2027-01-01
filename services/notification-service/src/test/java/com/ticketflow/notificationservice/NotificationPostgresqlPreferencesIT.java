package com.ticketflow.notificationservice;
import org.springframework.test.context.*;
@ActiveProfiles(value="postgresql",inheritProfiles=false)
class NotificationPostgresqlPreferencesIT extends NotificationPreferencesTest {
    @DynamicPropertySource static void postgres(DynamicPropertyRegistry p){NotificationPostgresqlProperties.register(p);}
}
