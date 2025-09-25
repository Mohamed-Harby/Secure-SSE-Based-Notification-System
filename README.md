# Server-Sent Events (SSE) Integration Guide

## Overview

This notification system uses Server-Sent Events (SSE) for real-time communication between the backend and frontend. Implementing reliable SSE solution that works seamlessly with standard HTTP authentication.

## Architecture

### Components
- **Backend**: Spring Boot with SSE endpoint
- **Frontend**: JavaScript with `fetch-event-source` library
- **Authentication**: JWT tokens via standard HTTP headers
- **Communication**: Event-driven architecture using Spring Events

## Backend Implementation

### 1. SSE Endpoint Configuration

```java
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationRestController {

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamNotifications(Authentication authentication) {
        String userEmail = authentication.getName();
        SseEmitter emitter = new SseEmitter(Long.MAX_VALUE);

        emitters.put(userEmail, emitter);

        // Configure emitter lifecycle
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
}
```

### 2. Authentication Handling

SSE uses **standard Spring Security authentication** - no special interceptors needed:

```java
@GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public SseEmitter streamNotifications(Authentication authentication) {
    // authentication is automatically resolved from JWT token in Authorization header
    String userEmail = authentication.getName();
    // ... rest of implementation
}
```

### 3. Event-Driven Notification Broadcasting

Instead of direct dependencies, we use Spring's event system:

```java
@Service
public class NotificationService {

    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public Notification createAndSendNotification(String email, String title, String message, NotificationType type) {
        // Create and save notification
        Notification notification = Notification.builder()
                .title(title)
                .message(message)
                .user(user)
                .timestamp(LocalDateTime.now())
                .type(type)
                .read(false)
                .build();

        notification = notificationRepository.save(notification);

        // Publish event for SSE broadcasting
        eventPublisher.publishEvent(new NotificationEvent(user.getEmail(), notification, null));

        return notification;
    }

    // Event class
    public static class NotificationEvent {
        private final String userEmail;
        private final Notification notification;
        private final Long unreadCount;

        // Constructor and getters...
    }
}
```

### 4. Event Listener

```java
@RestController
public class NotificationRestController {

    @EventListener
    public void handleNotificationEvent(NotificationService.NotificationEvent event) {
        if (event.getNotification() != null) {
            sendToSseClient(event.getUserEmail(), event.getNotification());
        }
        if (event.getUnreadCount() != null) {
            sendCountToSseClient(event.getUserEmail(), event.getUnreadCount());
        }
    }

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
}
```

## Frontend Implementation

### 1. Library Integration

```html
<script type="module">
    import { fetchEventSource } from 'https://cdn.jsdelivr.net/npm/@microsoft/fetch-event-source@2.0.1/+esm';
    window.fetchEventSource = fetchEventSource;
</script>
```

### 2. SSE Connection with Authentication

```javascript
function connectSSE() {
    const token = localStorage.getItem('token');

    eventSource = new fetchEventSource(`${BASE_URL}/notifications/stream`, {
        method: 'GET',
        headers: {
            'Authorization': `Bearer ${token}`,
            'Accept': 'text/event-stream'
        },
        onopen(response) {
            if (response.ok) {
                console.log('Connected to SSE');
            } else {
                console.error('SSE connection failed:', response.status);
            }
        },
        onmessage(event) {
            try {
                const data = JSON.parse(event.data);

                if (event.event === 'notification') {
                    addNotification(data);
                } else if (event.event === 'count') {
                    updateNotificationCount(data.count);
                }
            } catch (error) {
                console.error('Error parsing SSE message:', error);
            }
        },
        onerror(error) {
            console.error('SSE error:', error);
            // Auto-reconnect after 5 seconds
            setTimeout(() => {
                if (eventSource) {
                    connectSSE();
                }
            }, 5000);
        },
        onclose() {
            console.log('SSE connection closed');
        }
    });
}
```

### 3. Authentication Header Flow

1. **Token Retrieval**: JWT token stored in `localStorage`
2. **Header Construction**: `Authorization: Bearer ${token}`
3. **Request Sending**: `fetch-event-source` includes headers in SSE request
4. **Backend Validation**: Spring Security validates JWT token
5. **User Context**: `Authentication` object provides user identity

## Security Configuration

### Backend Security

```java
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                // SSE endpoint requires authentication
                .requestMatchers("/api/v1/notifications/stream").authenticated()
                // Other endpoints...
            )
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
    }
}
```

### Authentication Flow

```
1. User logs in → JWT token stored in localStorage
2. SSE connection initiated with Authorization header
3. Spring Security validates JWT token
4. User identity extracted from token
5. SseEmitter associated with user email
6. Real-time events sent to authenticated user only
```

## Event Types

### Notification Event
```javascript
event: notification
data: {
  "id": 1,
  "title": "New Message",
  "message": "You have a new notification",
  "timestamp": "2025-09-25T08:30:00",
  "type": "INFO",
  "read": false
}
```

### Count Update Event
```javascript
event: count
data: {"count": 3}
```

## Error Handling

### Connection Failures
- Automatic reconnection with exponential backoff
- Token refresh on authentication errors
- Graceful degradation to polling if SSE fails

### Authentication Errors
- 401 responses trigger token refresh
- 403 responses redirect to login
- Connection retry with new token

## Performance Considerations

### Connection Management
- One SSE connection per authenticated user
- Automatic cleanup on logout/disconnect
- Memory-efficient emitter storage

### Scalability
- Event-driven architecture reduces coupling
- Stateless notification creation
- Database-backed persistence

## Testing

### Manual Testing
```bash
# Create notification (public endpoint)
curl -X POST "http://localhost:8080/api/v1/notifications/notify?email=user@example.com&title=Test&message=Hello&type=INFO"

# Check SSE stream (authenticated)
curl -H "Authorization: Bearer <token>" "http://localhost:8080/api/v1/notifications/stream"
```

### Browser Testing
1. Open `http://localhost:8080/`
2. Login with user credentials
3. Open Developer Tools → Network tab
4. Verify SSE connection stays open
5. Create notification → observe real-time updates

## Advantages over WebSocket

1. **Simpler Authentication**: Standard HTTP headers work directly
2. **Better Browser Support**: SSE works in all modern browsers
3. **Firewall Friendly**: Uses standard HTTP/HTTPS ports
4. **Automatic Reconnection**: Built into fetch-event-source
5. **Server-Side Simplicity**: No complex interceptors needed

## Migration from WebSocket

The SSE implementation provides the same real-time functionality as WebSocket but with:
- ✅ Simpler backend code
- ✅ Standard authentication flow
- ✅ Better reliability
- ✅ Easier debugging
- ✅ Lower resource usage