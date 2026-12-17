package com.vigil.notifications;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationMailerTests {
    private static final NotificationSettings SMTP =
            new NotificationSettings(NotificationSettings.Mode.SMTP, "sender@example.org");

    @Test
    void rejectsPlaintextToNonLoopbackAndRejectsLoopbackAuthenticationWithoutTls() {
        var properties = properties("relay.example.invalid", false, false);
        assertThat(mailer(properties).enabled()).isFalse();
        properties.setHost("127.0.0.1");
        assertThat(mailer(properties).enabled()).isTrue();
        properties.getProperties().put("mail.smtp.auth", "true");
        assertThat(mailer(properties).enabled()).isFalse();
    }

    @Test
    void secureModeRequiresServerIdentityVerificationAndAuthenticationCredentials() {
        var properties = properties("relay.example.invalid", true, true);
        properties.getProperties().put("mail.smtp.ssl.checkserveridentity", "false");
        assertThat(mailer(properties).enabled()).isFalse();
        properties.getProperties().put("mail.smtp.ssl.checkserveridentity", "true");
        assertThat(mailer(properties).enabled()).isFalse();
        properties.setUsername("fixture-user");
        properties.setPassword("fixture-password");
        assertThat(mailer(properties).enabled()).isTrue();
    }

    private static MailProperties properties(String host, boolean startTls, boolean auth) {
        var properties = new MailProperties();
        properties.setHost(host);
        properties.getProperties().putAll(Map.of(
                "mail.smtp.starttls.enable", String.valueOf(startTls),
                "mail.smtp.starttls.required", String.valueOf(startTls),
                "mail.smtp.ssl.checkserveridentity", "true",
                "mail.smtp.auth", String.valueOf(auth)));
        return properties;
    }

    private static NotificationMailer mailer(MailProperties properties) {
        return new NotificationMailer(SMTP, properties,
                new StaticListableBeanFactory(Map.of("sender", new JavaMailSenderImpl()))
                        .getBeanProvider(JavaMailSender.class));
    }
}
