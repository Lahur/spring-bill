package hr.bill.spring_bill.dto.web.tenant;

import hr.bill.spring_bill.model.enums.HubAssetType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

@Builder
@Schema(description = "A tenant's hub-bill template/image override")
public record TenantHubAssetResponse(

        @Schema(description = "Which bundled hub-bill template/image this replaces")
        HubAssetType assetType,

        @Schema(description = "S3 object key of the uploaded file",
                example = "tenants/d7bf0898-db43-4d09-b727-9eac4ac0a5a1/hub/logo-6f1c....jpeg")
        String path
) {
}
