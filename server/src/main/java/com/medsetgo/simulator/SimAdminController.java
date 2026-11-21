package com.medsetgo.simulator;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** What the simulated systems were sent — the "SAP side" view of an integration, for demos and tests. */
@RestController
@RequestMapping("/sim/_inbox")
@ConditionalOnProperty(name = "medsetgo.simulator.enabled", havingValue = "true", matchIfMissing = true)
public class SimAdminController {

    private final SimState state;

    public SimAdminController(SimState state) {
        this.state = state;
    }

    @GetMapping
    public List<ObjectNode> received() {
        return state.received;
    }
}
