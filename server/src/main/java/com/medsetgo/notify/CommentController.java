package com.medsetgo.notify;

import com.medsetgo.access.Permission;
import com.medsetgo.access.RequiresPermission;
import com.medsetgo.auth.AuthInterceptor;
import com.medsetgo.auth.Principal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/cases/{caseId}/comments")
/** Reps follow their bookings, not reservations, but they talk about the items on them too. */
@RequiresPermission({Permission.CASE_VIEW, Permission.BOOKING_VIEW})
public class CommentController {

    private final CommentService comments;

    public CommentController(CommentService comments) {
        this.comments = comments;
    }

    public record NewComment(String body) {
    }

    @GetMapping
    public List<CommentService.CommentView> list(@PathVariable String caseId) {
        return comments.list(caseId);
    }

    @PostMapping
    public CommentService.CommentView add(HttpServletRequest request, @PathVariable String caseId, @RequestBody NewComment body) {
        return comments.add((Principal) request.getAttribute(AuthInterceptor.PRINCIPAL_ATTRIBUTE), caseId, body.body());
    }
}
