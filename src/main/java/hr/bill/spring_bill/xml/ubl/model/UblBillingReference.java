package hr.bill.spring_bill.xml.ubl.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import hr.bill.spring_bill.xml.ubl.UblNs;
import lombok.*;

/** Reference to a preceding invoice (EN16931 BG-3), e.g. the bill a storno cancels. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class UblBillingReference {

    @JacksonXmlProperty(namespace = UblNs.CAC, localName = "InvoiceDocumentReference")
    private InvoiceDocumentReference invoiceDocumentReference;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class InvoiceDocumentReference {

        @JacksonXmlProperty(namespace = UblNs.CBC, localName = "ID")
        private String id;

        @JacksonXmlProperty(namespace = UblNs.CBC, localName = "IssueDate")
        private String issueDate;
    }
}
