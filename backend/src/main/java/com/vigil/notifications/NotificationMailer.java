package com.vigil.notifications;

import com.vigil.notifications.NotificationDeliveryStore.Claim;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.mail.MailParseException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

@Component
class NotificationMailer {
    private static final Logger log = LoggerFactory.getLogger(NotificationMailer.class);
    private final boolean mock;
    private final Smtp smtp;

    private record Smtp(JavaMailSender sender, InternetAddress from) {}

    NotificationMailer(NotificationSettings settings, MailProperties properties,
                       ObjectProvider<JavaMailSender> senders) {
        mock = settings.mode() == NotificationSettings.Mode.MOCK;
        smtp = settings.mode() == NotificationSettings.Mode.SMTP ? configureSmtp(settings, properties, senders) : null;
    }

    boolean enabled() {
        return mock || smtp != null;
    }

    void send(Claim claim) {
        if (smtp == null) {
            return;
        }

        boolean recovered = claim.kind() == NotificationKind.RECOVERED;
        String heading = recovered ? "Monitor recovered" : "Monitor is down";
        String name = claim.monitorName().replaceAll("\\p{Cntrl}", " ").strip();
        String detail = recovered
                ? "Recovered at " + claim.recoveredAt() + ". Downtime: "
                    + Duration.between(claim.openedAt(), claim.recoveredAt()).toSeconds() + " seconds."
                : "Detected at " + claim.openedAt() + ". " + switch (claim.reason()) {
                    case STATUS_MISMATCH -> "The endpoint returned an unexpected HTTP status.";
                    case BLOCKED_TARGET -> "The network policy blocked the endpoint.";
                    case DNS_ERROR -> "DNS resolution failed.";
                    case CONNECTION_ERROR -> "The connection failed.";
                    case TLS_ERROR -> "TLS validation failed.";
                    case TIMEOUT -> "The check timed out.";
                };
        String plain = """
                VIGIL | Incident alert

                %s
                Monitor: %s
                %s

                View the incident history in your VIGIL dashboard.
                """.formatted(heading, name, detail);
        String html = """
                <!doctype html>
                <html lang="en"><body style="font:16px Arial,sans-serif;color:#172033;background:#f1f4f8;padding:24px">
                <main style="max-width:560px;margin:auto;background:#fff;padding:24px;border-top:4px solid #354b88">
                  <p style="font-size:14px;color:#354b88"><strong>VIGIL</strong> · Incident alert</p>
                  <h1 style="font-size:24px">%s</h1>
                  <p><strong>Monitor:</strong> %s</p>
                  <p>%s</p>
                  <p>View the incident history in your VIGIL dashboard.</p>
                </main>
                </body></html>
                """.formatted(heading, HtmlUtils.htmlEscape(name), HtmlUtils.htmlEscape(detail));
        try {
            var message = smtp.sender().createMimeMessage();
            var helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(smtp.from());
            helper.setTo(mailbox(claim.recipient()));
            helper.setSubject("VIGIL | " + heading);
            helper.setText(plain, html);
            message.setHeader("Message-ID", "<vigil-" + claim.id() + "@vigil.invalid>");
            smtp.sender().send(message);
        } catch (MessagingException failure) {
            throw new MailParseException("Could not prepare the notification email.", failure);
        }
    }

    private static InternetAddress mailbox(String value) throws MessagingException {
        if (!StringUtils.hasText(value) || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new MessagingException("Invalid mailbox.");
        }
        InternetAddress[] addresses = InternetAddress.parse(value, true);
        if (addresses.length != 1 || addresses[0].isGroup()) {
            throw new MessagingException("A single mailbox is required.");
        }
        addresses[0].validate();
        return addresses[0];
    }

    private static Smtp configureSmtp(NotificationSettings settings, MailProperties properties,
                                      ObjectProvider<JavaMailSender> senders) {
        String problem = transportProblem(properties);
        if (problem != null) {
            log.warn("SMTP delivery is paused. {}", problem);
            return null;
        }
        try {
            InternetAddress from = mailbox(settings.from());
            return new Smtp(senders.getObject(), from);
        } catch (MessagingException failure) {
            log.warn("SMTP delivery is paused. SMTP_FROM must be a single valid email address.");
        } catch (BeansException failure) {
            log.warn("SMTP delivery is paused. The mail sender could not initialize ({}).",
                    failure.getClass().getSimpleName());
        }
        return null;
    }

    private static String transportProblem(MailProperties properties) {
        String host = properties.getHost();
        if (!StringUtils.hasText(host)) {
            return "SMTP_HOST is required in SMTP mode.";
        }
        boolean auth = Boolean.parseBoolean(properties.getProperties().get("mail.smtp.auth"));
        boolean tls = Boolean.parseBoolean(properties.getProperties().get("mail.smtp.starttls.enable"))
                && Boolean.parseBoolean(properties.getProperties().get("mail.smtp.starttls.required"));
        if (!tls && (auth || !("127.0.0.1".equals(host) || "::1".equals(host)))) {
            return "SMTP requires STARTTLS except for unauthenticated loopback fixtures.";
        }
        if (tls && !Boolean.parseBoolean(properties.getProperties().get("mail.smtp.ssl.checkserveridentity"))) {
            return "SMTP requires TLS hostname verification.";
        }
        if (auth && (!StringUtils.hasText(properties.getUsername())
                || !StringUtils.hasText(properties.getPassword()))) {
            return "SMTP_USERNAME and SMTP_PASSWORD are required with SMTP authentication.";
        }
        if (!auth && (StringUtils.hasText(properties.getUsername()) || StringUtils.hasText(properties.getPassword()))) {
            return "Clear SMTP credentials when SMTP authentication is disabled.";
        }
        return null;
    }
}
