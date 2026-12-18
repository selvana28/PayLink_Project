package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Notification;

public interface NotificationSender {
    void send(Notification notification);
}