package com.medsetgo.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Drains the outbox. There is no mail server in the demo, so "sending" is a
 * log line and a SENT stamp; swapping in SMTP or SES is one implementation of
 * {@link #deliver}. Retries three times before giving up.
 */
@Component
public class EmailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(EmailDispatcher.class);

    private final EmailMessageRepository outbox;

    public EmailDispatcher(EmailMessageRepository outbox) {
        this.outbox = outbox;
    }

    @Scheduled(fixedDelayString = "${medsetgo.notifications.email-tick-ms:10000}")
    @Transactional
    public int drain() {
        int sent = 0;
        for (EmailMessage m : outbox.findByStatusOrderByCreatedAtAsc(EmailMessage.Status.QUEUED, PageRequest.of(0, 100))) {
            try {
                deliver(m);
                m.sent();
                sent++;
            } catch (RuntimeException e) {
                m.failed(e.getMessage());
            }
        }
        return sent;
    }

    void deliver(EmailMessage m) {
        log.info("[email simulated] to {} <{}>: {}", m.getRecipient(), m.getToAddress(), m.getSubject());
    }
}
