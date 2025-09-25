package com.poc.notification.controller;

import com.poc.notification.model.Notification;
import com.poc.notification.model.NotificationType;
import com.poc.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationRestController {

    private final NotificationService notificationService;
    private final Map<String, SseEmitter> emitters = new ConcurrentHashMap<>();

    @GetMapping
    public ResponseEntity<List<Notification>> getUserNotifications(Authentication authentication) {
        List<Notification> notifications = notificationService.getUserNotifications(authentication);
        return ResponseEntity.ok(notifications);
    }

    @GetMapping("/unread-count")
    public ResponseEntity<Map<String, Long>> getUnreadCount(Authentication authentication) {
        long count = notificationService.getUnreadCount(authentication);
        return ResponseEntity.ok(Map.of("count", count));
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamNotifications(Authentication authentication) {
        String userEmail = authentication.getName();
        SseEmitter emitter = new SseEmitter(Long.MAX_VALUE);

        emitters.put(userEmail, emitter);

        emitter.onCompletion(() -> emitters.remove(userEmail));
        emitter.onTimeout(() -> emitters.remove(userEmail));
        emitter.onError((throwable) -> emitters.remove(userEmail));

        // Send initial unread count
        try {
            long unreadCount = notificationService.getUnreadCount(authentication);
            emitter.send(SseEmitter.event()
                    .name("count")
                    .data(Map.of("count", unreadCount)));
        } catch (IOException e) {
            emitter.completeWithError(e);
        }

        return emitter;
    }

    @PostMapping("/{userEmail}")
    public ResponseEntity<Notification> sendNotificationToUser(
            @PathVariable String userEmail,
            @RequestParam String title,
            @RequestParam String message,
            @RequestParam(defaultValue = "INFO") NotificationType type) {
        Notification notification = notificationService.createAndSendNotification(userEmail, title, message, type);
        return ResponseEntity.ok(notification);
    }

    @PutMapping("/{notificationId}/read")
    public ResponseEntity<Void> markAsRead(@PathVariable Long notificationId, Authentication authentication) {
        notificationService.markAsRead(notificationId, authentication);
        return ResponseEntity.ok().build();
    }

    // Public endpoint for creating notifications (can be called from terminal/Postman)
    @PostMapping("/notify")
    public ResponseEntity<Notification> createNotification(
            @RequestParam String email,
            @RequestParam String title,
            @RequestParam String message,
            @RequestParam(defaultValue = "INFO") NotificationType type) {
        Notification notification = notificationService.createAndSendNotification(email, title, message, type);
        return ResponseEntity.ok(notification);
    }

    // Event listener for notification events
    @EventListener
    public void handleNotificationEvent(NotificationService.NotificationEvent event) {
        if (event.getNotification() != null) {
            // Send notification to SSE client
            sendToSseClient(event.getUserEmail(), event.getNotification());
        }

        if (event.getUnreadCount() != null) {
            // Send count update to SSE client
            sendCountToSseClient(event.getUserEmail(), event.getUnreadCount());
        }
    }

    // Method to send notification to SSE clients
    private void sendToSseClient(String userEmail, Notification notification) {
        SseEmitter emitter = emitters.get(userEmail);
        if (emitter != null) {
            try {
                emitter.send(SseEmitter.event()
                        .name("notification")
                        .data(notification));
            } catch (IOException e) {
                emitters.remove(userEmail);
            }
        }
    }

    // Method to send count update to SSE clients
    private void sendCountToSseClient(String userEmail, long count) {
        SseEmitter emitter = emitters.get(userEmail);
        if (emitter != null) {
            try {
                emitter.send(SseEmitter.event()
                        .name("count")
                        .data(Map.of("count", count)));
            } catch (IOException e) {
                emitters.remove(userEmail);
            }
        }
    }
}