package com.example.mail.service;

public interface SesInboundNotificationService {

    void handle(String sesNotificationJson);
}