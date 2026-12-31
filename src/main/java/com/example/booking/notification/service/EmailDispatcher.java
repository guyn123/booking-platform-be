package com.example.booking.notification.service;

/**
 * Cổng gửi email trừu tượng (triển khai thực tế qua SMTP hoặc chế độ ghi log local).
 */
public interface EmailDispatcher {

    void dispatch(EmailTemplateRenderer.RenderedEmail email);
}
