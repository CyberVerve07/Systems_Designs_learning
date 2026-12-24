package com.systemdesign.eventsourcing.controller;

import com.systemdesign.eventsourcing.domain.BankAccountAggregate;
import com.systemdesign.eventsourcing.projection.AccountSummaryEntity;
import com.systemdesign.eventsourcing.service.BankAccountEventService;
import com.systemdesign.eventsourcing.store.EventEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accounts")
public class BankAccountController {

    private final BankAccountEventService accountService;

    public BankAccountController(BankAccountEventService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    public ResponseEntity<BankAccountAggregate> createAccount(@RequestBody Map<String, Object> req) {
        String ownerName = (String) req.get("ownerName");
        BigDecimal initialBalance = new BigDecimal(req.getOrDefault("initialBalance", "0").toString());
        return ResponseEntity.ok(accountService.createAccount(ownerName, initialBalance));
    }

    @PostMapping("/{id}/deposit")
    public ResponseEntity<BankAccountAggregate> deposit(@PathVariable String id,
                                                        @RequestBody Map<String, BigDecimal> req) {
        return ResponseEntity.ok(accountService.deposit(id, req.get("amount")));
    }

    @PostMapping("/{id}/withdraw")
    public ResponseEntity<BankAccountAggregate> withdraw(@PathVariable String id,
                                                         @RequestBody Map<String, BigDecimal> req) {
        return ResponseEntity.ok(accountService.withdraw(id, req.get("amount")));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AccountSummaryEntity> getSummary(@PathVariable String id) {
        return ResponseEntity.ok(accountService.getReadSummary(id));
    }

    @GetMapping("/{id}/history")
    public ResponseEntity<BankAccountAggregate> timeTravel(@PathVariable String id,
                                                           @RequestParam long atVersion) {
        return ResponseEntity.ok(accountService.getAccountStateAtVersion(id, atVersion));
    }

    @GetMapping("/{id}/events")
    public ResponseEntity<List<EventEntity>> getEvents(@PathVariable String id) {
        return ResponseEntity.ok(accountService.getAuditHistory(id));
    }
}
