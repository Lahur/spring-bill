package hr.bill.spring_bill.mapper;

import hr.bill.spring_bill.dto.web.bill.BillItemRequest;
import hr.bill.spring_bill.dto.web.bill.draft.BillDraftItemDto;
import hr.bill.spring_bill.dto.web.bill.draft.BillDraftRequest;
import hr.bill.spring_bill.dto.web.bill.draft.BillDraftResponse;
import hr.bill.spring_bill.model.BillDraftEntity;
import hr.bill.spring_bill.model.BillDraftItemEntity;
import hr.bill.spring_bill.model.enums.BillType;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.math.BigDecimal;
import java.util.List;

@Mapper(componentModel = "spring")
public interface BillDraftMapper {

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "tenantId", ignore = true)
    @Mapping(target = "billType", source = "billType")
    BillDraftEntity toBillDraftEntity(BillDraftRequest request, BillType billType);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "tenantId", ignore = true)
    @Mapping(target = "name", source = "billItemName")
    @Mapping(target = "description", source = "billItemDescription")
    BillDraftItemEntity toBillDraftItemEntity(BillDraftItemDto item);

    List<BillItemRequest> toBillItemRequests(List<BillDraftItemDto> items);

    BillDraftResponse toBillDraftResponse(BillDraftEntity entity, BigDecimal baseAmount, BigDecimal taxAmount, BigDecimal totalAmount);

    @Mapping(target = "billItemName", source = "name")
    @Mapping(target = "billItemDescription", source = "description")
    BillDraftItemDto toBillDraftItemDto(BillDraftItemEntity item);
}
