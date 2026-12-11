package io.stockflow.web;

import io.stockflow.agent.*;
import io.stockflow.audit.Audited;
import io.stockflow.ops.RateLimit;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/agent")
@SecurityRequirement(name="bearer")
@Tag(name="StockFlow Agent")
@PreAuthorize("hasAuthority('OPS_READ')")
public class AgentController {
    private final AgentExecution agent;
    private final Proposals proposals;
    private final ModelPlanner model;
    private final RateLimit rate;

    public AgentController(AgentExecution agent,Proposals proposals,ModelPlanner model,RateLimit rate) {
        this.agent=agent; this.proposals=proposals; this.model=model; this.rate=rate;
    }

    public record Question(@NotBlank @Size(max=1200) String question) {}
    public record Decision(@NotNull Boolean approve) {}

    @GetMapping("/mode")
    public Api<?> mode() { return Api.ok(Map.of("mode",model.mode())); }

    @PostMapping("/sessions")
    public Api<?> create(Authentication a) { return Api.ok(agent.create(actor(a))); }

    @GetMapping("/sessions")
    public Api<?> list(Authentication a) { return Api.ok(agent.sessions(actor(a))); }

    @GetMapping("/sessions/{id}")
    public Api<?> session(Authentication a,@PathVariable UUID id) { return Api.ok(agent.session(actor(a),id.toString())); }

    @PostMapping("/sessions/{id}/run")
    @Audited(action="AGENT_RUN", resource="AGENT_SESSION")
    public Api<?> run(Authentication a,@PathVariable UUID id,@Valid @RequestBody Question question) {
        rate.check("agent",actor(a),12,true);
        return Api.ok(agent.run(actor(a),id.toString(),question.question(),operator(a)));
    }

    @GetMapping("/executions/{id}")
    public Api<?> execution(Authentication a,@PathVariable UUID id) { return Api.ok(agent.execution(actor(a),id.toString())); }

    @GetMapping("/proposals")
    public Api<?> proposals(Authentication a) { return Api.ok(proposals.list(actor(a),operator(a))); }

    public enum ProposalState {
        PENDING_APPROVAL, APPROVED, EXECUTING, EXECUTED, REJECTED, FAILED, EXPIRED
    }

    @GetMapping("/proposals/page")
    public Api<?> proposalPage(Authentication a,@RequestParam(required=false) ProposalState state,
                               @RequestParam(defaultValue="1") int page) {
        int size=10;
        int offset=io.stockflow.model.Models.Page.offset(page,size);
        var rows=proposals.page(actor(a),operator(a),state==null ? null : state.name(),offset,size+1);
        return Api.ok(Map.of("page",page,"items",rows.stream().limit(size).toList(),"hasNext",rows.size()>size));
    }

    @PostMapping("/proposals/{id}/decision")
    @PreAuthorize("hasAuthority('OPS_WRITE')")
    @Audited(action="AGENT_APPROVAL", resource="PROPOSAL")
    public Api<?> decide(Authentication a,@PathVariable UUID id,@Valid @RequestBody Decision command) {
        return Api.ok(proposals.decide(id.toString(),actor(a),command.approve()));
    }

    private long actor(Authentication a) { return Long.parseLong(a.getName()); }

    private boolean operator(Authentication a) {
        return a.getAuthorities().stream().anyMatch(p -> p.getAuthority().equals("OPS_WRITE"));
    }
}
