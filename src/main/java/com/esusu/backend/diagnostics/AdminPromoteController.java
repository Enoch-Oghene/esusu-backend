package com.esusu.backend.diagnostics;

import com.esusu.backend.security.AuthenticatedUser;
import com.esusu.backend.user.Role;
import com.esusu.backend.user.User;
import com.esusu.backend.user.UserRepository;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/v1/diagnostics")
@Profile("sandbox")
public class AdminPromoteController {

    private static final Logger log = LoggerFactory.getLogger(AdminPromoteController.class);

    private final UserRepository users;

    public AdminPromoteController(UserRepository users) {
        this.users = users;
    }

    @PostMapping("/promote-admin")
    @Transactional
    public Map<String, Object> promote(@AuthenticationPrincipal AuthenticatedUser caller) {
        User u = users.findById(caller.userId()).orElseThrow(() ->
                new IllegalStateException("Authenticated user missing from DB"));
        Role previous = u.getRole();
        u.setRole(Role.ADMIN);
        users.save(u);
        log.warn("SANDBOX_BYPASS role_promoted phone={} from={} to=ADMIN - never use in live",
                u.getPhone(), previous);
        return Map.of(
                "phone", u.getPhone(),
                "oldRole", previous.name(),
                "newRole", "ADMIN",
                "reminder", "Re-authenticate to receive a fresh token with the ADMIN claim."
        );
    }
}
