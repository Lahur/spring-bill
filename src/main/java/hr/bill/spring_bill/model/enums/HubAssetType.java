package hr.bill.spring_bill.model.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * A tenant's override of one of hub-bill's bundled templates/images, sent to hub-bill as a presigned R2
 * URL in each render request's {@code assets}; hub-bill falls back to its bundled file without one.
 */
@Getter
@RequiredArgsConstructor
public enum HubAssetType {

    OUTGOING_BILL("outgoing-bill", true),
    OUTGOING_BILL_INFO("outgoing-bill-info", true),
    INGOING_BILL("ingoing-bill", true),
    LOGO("logo", false),
    DEFAULT_SIGNATURE("default-signature", false),
    DEFAULT_SIGNATURE_WITH_STAMP("default-signature-with-stamp", false);

    /** Used in the R2 object key. */
    private final String slug;

    /** An HTML template; otherwise an image. */
    private final boolean template;
}
