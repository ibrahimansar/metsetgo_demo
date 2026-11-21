package com.medsetgo.notify;

import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.auth.Principal;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.service.CaseService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Comments on a case. An @username reaches that person; everyone involved in the case hears about the rest. */
@Service
public class CommentService {

    private static final Pattern MENTION = Pattern.compile("@([a-z0-9][a-z0-9._@-]{2,60})");

    private final CaseCommentRepository comments;
    private final CaseService cases;
    private final NotificationService notify;

    public CommentService(CaseCommentRepository comments, CaseService cases, NotificationService notify) {
        this.comments = comments;
        this.cases = cases;
        this.notify = notify;
    }

    public record CommentView(String id, String author, String authorName, String body, java.time.Instant createdAt, List<String> mentions) {
        static CommentView of(CaseComment c) {
            return new CommentView(c.getId(), c.getAuthor(), c.getAuthorName(), c.getBody(), c.getCreatedAt(), CommentService.mentions(c.getBody()));
        }
    }

    public List<CommentView> list(String caseId) {
        cases.require(caseId);
        return comments.findByCaseIdOrderByCreatedAtAsc(caseId).stream().map(CommentView::of).toList();
    }

    @Transactional
    public CommentView add(Principal author, String caseId, String body) {
        if (body == null || body.isBlank()) throw new ApiErrors.BadRequest("Write something first");
        if (body.length() > 4000) throw new ApiErrors.BadRequest("Comment is too long (4000 characters)");
        SurgicalCase c = cases.require(caseId);
        CaseComment saved = comments.save(new CaseComment(caseId, author.username(), author.displayName(), body.trim()));

        String tenant = author.tenantId();
        String excerpt = body.length() > 180 ? body.substring(0, 180) + "…" : body;
        Set<String> mentioned = new LinkedHashSet<>();
        for (String m : mentions(body)) mentioned.addAll(notify.user(tenant, m));
        notify.send(tenant, mentioned, NotificationService.Draft.of(NotificationCategory.MENTIONS, Severity.INFO,
                "%s mentioned you on %s".formatted(author.displayName(), c.getCaseNumber()), excerpt, null)
                .forCase(c.getId(), c.getCaseNumber(), "COMMENT", author.username()).forBooking(c.getBookingId()));

        // Everyone else who is part of this case: its rep, its booker, and whoever commented before.
        Set<String> involved = new LinkedHashSet<>(notify.linkedTo(tenant, c.getRepId()));
        involved.addAll(notify.user(tenant, c.getBookedBy()));
        comments.findByCaseIdOrderByCreatedAtAsc(caseId).forEach(x -> involved.addAll(notify.user(tenant, x.getAuthor())));
        involved.removeAll(mentioned);
        notify.send(tenant, involved, NotificationService.Draft.of(NotificationCategory.COMMENTS, Severity.INFO,
                "%s commented on %s".formatted(author.displayName(), c.getCaseNumber()), excerpt, null)
                .forCase(c.getId(), c.getCaseNumber(), "COMMENT", author.username()).forBooking(c.getBookingId()));
        return CommentView.of(saved);
    }

    static List<String> mentions(String body) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = MENTION.matcher(body == null ? "" : body.toLowerCase());
        while (m.find()) {
            String name = m.group(1);
            while (name.endsWith(".") || name.endsWith("-")) name = name.substring(0, name.length() - 1);
            found.add(name);
        }
        return List.copyOf(found);
    }
}
