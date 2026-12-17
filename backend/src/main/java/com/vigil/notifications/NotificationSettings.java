package com.vigil.notifications;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("vigil.notifications")
record NotificationSettings(Mode mode, String from) {
    enum Mode { OFF, MOCK, SMTP }

    NotificationSettings {
        if (mode == null) {
            mode = Mode.OFF;
        }
    }
}
