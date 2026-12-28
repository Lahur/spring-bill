package hr.bill.spring_bill.service;

import hr.bill.spring_bill.dao.BillStatusChangeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class BillStatusChangeCleanupScheduler {

    private final BillStatusChangeRepository repository;

    private final TenantService tenantService;

    @Value("${bill.schedule.status-change-retention}")
    private Duration retention;

    @Scheduled(cron = "${bill.schedule.status-change-cleanup-cron}")
    public void deleteExpired() {
        Instant cutoff = Instant.now().minus(retention);
        tenantService.forEachTenant("bill status change cleanup", () ->
                log.info("Deleted {} bill status change(s) older than {}",
                        repository.deleteAllChangedBefore(cutoff), cutoff));
    }
}
