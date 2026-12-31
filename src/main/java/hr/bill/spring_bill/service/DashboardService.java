package hr.bill.spring_bill.service;

import hr.bill.spring_bill.dao.BillRepository;
import hr.bill.spring_bill.dao.BillStatusChangeRepository;
import hr.bill.spring_bill.dao.MonthlySummaryRepository;
import hr.bill.spring_bill.dao.projection.DailyTotalProjection;
import hr.bill.spring_bill.dto.web.dashboard.BillStatusChangeResponse;
import hr.bill.spring_bill.dto.web.dashboard.DailyTotalResponse;
import hr.bill.spring_bill.dto.web.dashboard.DashboardSummaryResponse;
import hr.bill.spring_bill.dto.web.dashboard.MonthlySummaryResponse;
import hr.bill.spring_bill.model.MonthlySummaryEntity;
import hr.bill.spring_bill.model.enums.BillType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardService {

    private final BillRepository billRepository;

    private final MonthlySummaryRepository monthlySummaryRepository;

    private final BillStatusChangeRepository billStatusChangeRepository;

    public DashboardSummaryResponse getSummary() {
        log.debug("Building dashboard summary for current month");
        LocalDateTime from = LocalDate.now(CroatianTimeZone.ZONE).withDayOfMonth(1).atStartOfDay();
        LocalDateTime to = from.plusMonths(1);

        BigDecimal salesPaidTotal = billRepository.sumPaidAmountByBillTypeNotAndBillDateBetween(
                BillType.INGOING_BILL.name(), from, to);
        BigDecimal salesUnpaidTotal = nonNegative(billRepository.sumUnpaidAmountByBillTypeNotAndBillDateBetween(
                BillType.INGOING_BILL.name(), from, to));
        BigDecimal purchasesPaidTotal = billRepository.sumPaidAmountByBillTypeAndBillDateBetween(
                BillType.INGOING_BILL.name(), from, to);
        BigDecimal purchasesUnpaidTotal = nonNegative(billRepository.sumUnpaidAmountByBillTypeAndBillDateBetween(
                BillType.INGOING_BILL.name(), from, to));

        return DashboardSummaryResponse.builder()
                .salesPaidTotal(salesPaidTotal)
                .salesUnpaidTotal(salesUnpaidTotal)
                .purchasesPaidTotal(purchasesPaidTotal)
                .purchasesUnpaidTotal(purchasesUnpaidTotal)
                .build();
    }

    public List<DailyTotalResponse> getDailySales(LocalDate from, LocalDate to) {
        log.debug("Building daily sales totals from {} to {}", from, to);
        Map<LocalDate, BigDecimal> totalsByDay = billRepository
                .sumDailyTotalsByBillTypeNot(BillType.INGOING_BILL.name(), from.atStartOfDay(), to.plusDays(1).atStartOfDay())
                .stream()
                .collect(Collectors.toMap(DailyTotalProjection::getDay, DailyTotalProjection::getTotal));

        List<DailyTotalResponse> result = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            result.add(DailyTotalResponse.builder()
                    .date(date)
                    .total(totalsByDay.getOrDefault(date, BigDecimal.ZERO))
                    .build());
        }
        return result;
    }

    public List<MonthlySummaryResponse> getMonthlySummaries(int months) {
        log.debug("Fetching last {} monthly summaries", months);
        List<MonthlySummaryEntity> entities = monthlySummaryRepository.findAllByOrderByMonthDesc(PageRequest.of(0, months));
        return entities.stream()
                .sorted(Comparator.comparing(MonthlySummaryEntity::getMonth))
                .map(entity -> MonthlySummaryResponse.builder()
                        .month(entity.getMonth())
                        .salesPaidTotal(entity.getSalesPaidTotal())
                        .salesUnpaidTotal(nonNegative(entity.getSalesUnpaidTotal()))
                        .purchasesPaidTotal(entity.getPurchasesPaidTotal())
                        .purchasesUnpaidTotal(nonNegative(entity.getPurchasesUnpaidTotal()))
                        .build())
                .toList();
    }

    /** Every status change still kept, newest first; {@link BillStatusChangeCleanupScheduler} purges old ones. */
    public List<BillStatusChangeResponse> getStatusChanges() {
        log.debug("Fetching recent bill status changes");
        return billStatusChangeRepository.findAllByOrderByChangedAtDesc().stream()
                .map(change -> BillStatusChangeResponse.builder()
                        .id(change.getId())
                        .systemId(change.getSystemId())
                        .fullBillId(change.getFullBillId())
                        .clientName(change.getClientName())
                        .billType(change.getBillType())
                        .oldStatus(change.getOldStatus())
                        .newStatus(change.getNewStatus())
                        .changedAt(change.getChangedAt())
                        .build())
                .toList();
    }

    /** Floors a negative unpaid total at zero; passes {@code null} through unchanged. */
    private static BigDecimal nonNegative(BigDecimal value) {
        return value != null && value.signum() < 0 ? BigDecimal.ZERO : value;
    }
}