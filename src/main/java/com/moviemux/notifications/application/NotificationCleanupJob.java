package com.moviemux.notifications.application;

import com.moviemux.notifications.adapter.NotificationPostgres;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class NotificationCleanupJob {
    private final NotificationPostgres store;
    public NotificationCleanupJob(NotificationPostgres store) { this.store=store; }
    @Scheduled(initialDelay=60000,fixedDelayString="PT5M")
    public void cleanup() { store.deleteExpired(); }
}
