package hr.bill.spring_bill.service;

import hr.bill.spring_bill.config.tenant.TenantContext;
import hr.bill.spring_bill.dao.TenantHubAssetRepository;
import hr.bill.spring_bill.dto.bill_pdf.common.HubAssetUrls;
import hr.bill.spring_bill.dto.web.tenant.TenantHubAssetResponse;
import hr.bill.spring_bill.exception.NotFoundException;
import hr.bill.spring_bill.model.TenantHubAssetEntity;
import hr.bill.spring_bill.model.enums.HubAssetType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The current tenant's hub-bill templates/images: files in S3, only their keys in the database. */
@Slf4j
@Service
@RequiredArgsConstructor
public class TenantHubAssetService {

    /** Only has to outlive the hub-bill call it's sent with; hub-bill caches the content itself. */
    private static final Duration PRESIGNED_URL_TTL = Duration.ofMinutes(5);

    private final TenantHubAssetRepository tenantHubAssetRepository;

    private final S3StorageService s3StorageService;

    public List<TenantHubAssetResponse> findAll() {
        log.debug("Fetching hub assets for tenant {}", TenantContext.require());
        return tenantHubAssetRepository.findAllByOrderByAssetType().stream()
                .map(TenantHubAssetService::toResponse)
                .toList();
    }

    @Transactional
    public TenantHubAssetResponse save(HubAssetType assetType, MultipartFile file) {
        UUID tenantId = TenantContext.require();
        log.info("Uploading hub asset {} for tenant {}", assetType, tenantId);
        String extension = validateAndGetExtension(assetType, file);
        // A fresh key per upload: hub-bill caches by key, so a replaced file must never reuse one.
        String key = "tenants/" + tenantId + "/hub/" + assetType.getSlug() + "-" + UUID.randomUUID() + "." + extension;
        s3StorageService.upload(key, file);

        TenantHubAssetEntity entity = tenantHubAssetRepository.findByAssetType(assetType)
                .orElseGet(() -> TenantHubAssetEntity.builder().assetType(assetType).build());
        entity.setPath(key);
        TenantHubAssetEntity saved = tenantHubAssetRepository.save(entity);
        log.info("Uploaded hub asset {} for tenant {} to {}", assetType, tenantId, key);
        return toResponse(saved);
    }

    @Transactional
    public void delete(HubAssetType assetType) {
        log.info("Removing hub asset {} for tenant {}", assetType, TenantContext.require());
        TenantHubAssetEntity entity = tenantHubAssetRepository.findByAssetType(assetType)
                .orElseThrow(() -> new NotFoundException("Tenant has no hub asset " + assetType));
        tenantHubAssetRepository.delete(entity);
    }

    /** A short-lived download URL for each of {@code assetTypes} the current tenant has uploaded. */
    public Map<HubAssetType, String> presignedUrls(HubAssetType... assetTypes) {
        Map<HubAssetType, String> urls = new EnumMap<>(HubAssetType.class);
        tenantHubAssetRepository.findAllByAssetTypeIn(List.of(assetTypes)).forEach(asset ->
                urls.put(asset.getAssetType(), s3StorageService.presignGet(asset.getPath(), PRESIGNED_URL_TTL)));
        return urls;
    }

    /**
     * {@link #presignedUrls} as the {@code assets} of a hub-bill render request; pass only the assets that
     * request's template uses. hub-bill renders its bundled file for each one left null.
     */
    public HubAssetUrls assetUrls(HubAssetType... assetTypes) {
        Map<HubAssetType, String> urls = presignedUrls(assetTypes);
        return HubAssetUrls.builder()
                .outgoingBill(urls.get(HubAssetType.OUTGOING_BILL))
                .outgoingBillInfo(urls.get(HubAssetType.OUTGOING_BILL_INFO))
                .ingoingBill(urls.get(HubAssetType.INGOING_BILL))
                .logo(urls.get(HubAssetType.LOGO))
                .defaultSignature(urls.get(HubAssetType.DEFAULT_SIGNATURE))
                .defaultSignatureWithStamp(urls.get(HubAssetType.DEFAULT_SIGNATURE_WITH_STAMP))
                .build();
    }

    private static String validateAndGetExtension(HubAssetType assetType, MultipartFile file) {
        String contentType = file.getContentType();
        if (file.isEmpty() || contentType == null) {
            throw new IllegalArgumentException("Uploaded file must be non-empty and have a content type");
        }
        if (assetType.isTemplate()) {
            if (!contentType.startsWith("text/html")) {
                throw new IllegalArgumentException(assetType + " must be an HTML file (text/html), got " + contentType);
            }
            return "html";
        }
        if (!contentType.startsWith("image/")) {
            throw new IllegalArgumentException(assetType + " must be an image, got " + contentType);
        }
        String subtype = contentType.substring("image/".length()).split(";")[0].trim();
        return switch (subtype) {
            case "jpeg" -> "jpg";
            case "svg+xml" -> "svg";
            default -> subtype;
        };
    }

    private static TenantHubAssetResponse toResponse(TenantHubAssetEntity entity) {
        return TenantHubAssetResponse.builder()
                .assetType(entity.getAssetType())
                .path(entity.getPath())
                .build();
    }
}
