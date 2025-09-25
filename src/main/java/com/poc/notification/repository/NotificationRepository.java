package com.poc.notification.repository;

import com.poc.notification.model.Notification;
import com.poc.notification.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findByUserOrderByTimestampDesc(User user);

    List<Notification> findByUserAndReadOrderByTimestampDesc(User user, boolean read);

    long countByUserAndRead(User user, boolean read);
}