package com.poc.notification.service;

import com.poc.notification.model.Notification;
import com.poc.notification.model.NotificationType;
import com.poc.notification.model.User;
import com.poc.notification.repository.NotificationRepository;
import com.poc.notification.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public Notification createAndSendNotification(String email, String title, String message, NotificationType type) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        Notification notification = Notification.builder()
                .title(title)
                .message(message)
                .user(user)
                .timestamp(LocalDateTime.now())
                .type(type)
                .read(false)
                .build();

        notification = notificationRepository.save(notification);

        // Publish event for SSE notification
        eventPublisher.publishEvent(new NotificationEvent(user.getEmail(), notification, null));

        return notification;
    }

    public List<Notification> getUserNotifications(Authentication authentication) {
        String email = authentication.getName();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        return notificationRepository.findByUserOrderByTimestampDesc(user);
    }

    public long getUnreadCount(Authentication authentication) {
        String email = authentication.getName();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        return notificationRepository.countByUserAndRead(user, false);
    }

    @Transactional
    public void markAsRead(Long notificationId, Authentication authentication) {
        String email = authentication.getName();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        Notification notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new RuntimeException("Notification not found"));

        if (!notification.getUser().getId().equals(user.getId())) {
            throw new RuntimeException("Unauthorized access to notification");
        }

        notification.setRead(true);
        notificationRepository.save(notification);

        // Publish event for count update
        long unreadCount = notificationRepository.countByUserAndRead(user, false);
        eventPublisher.publishEvent(new NotificationEvent(email, null, unreadCount));
    }

    // Event class for notifications
    public static class NotificationEvent {
        private final String userEmail;
        private final Notification notification;
        private final Long unreadCount;

        public NotificationEvent(String userEmail, Notification notification, Long unreadCount) {
            this.userEmail = userEmail;
            this.notification = notification;
            this.unreadCount = unreadCount;
        }

        public String getUserEmail() { return userEmail; }
        public Notification getNotification() { return notification; }
        public Long getUnreadCount() { return unreadCount; }
    }
}