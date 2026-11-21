package com.medsetgo.notify;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EmailMessageRepository extends JpaRepository<EmailMessage, String> {

    List<EmailMessage> findByStatusOrderByCreatedAtAsc(EmailMessage.Status status, Pageable page);

    List<EmailMessage> findAllByOrderByCreatedAtDesc(Pageable page);

    List<EmailMessage> findByRecipientOrderByCreatedAtDesc(String recipient, Pageable page);
}
