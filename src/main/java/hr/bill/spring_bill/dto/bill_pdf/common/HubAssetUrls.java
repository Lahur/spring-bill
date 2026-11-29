package hr.bill.spring_bill.dto.bill_pdf.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

/**
 * Presigned S3 URLs of the tenant's overrides of hub-bill's bundled templates/images, sent as
 * {@code assets} in every render request. hub-bill uses its bundled file for every one left null.
 */
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record HubAssetUrls(
        String outgoingBill,
        String outgoingBillInfo,
        String ingoingBill,
        String logo,
        String defaultSignature,
        String defaultSignatureWithStamp
) {}
