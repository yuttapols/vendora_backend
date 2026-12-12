package com.vendora.common.notification;

record OutboxMessage(long id, String template, String recipient, String locale, String payload, int attempts) {}
