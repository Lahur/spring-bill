package hr.bill.spring_bill.web;

import hr.bill.spring_bill.AbstractIntegrationTest;
import hr.bill.spring_bill.config.tenant.TenantContext;
import hr.bill.spring_bill.dao.TenantApiKeyRepository;
import hr.bill.spring_bill.dao.TenantHubAssetRepository;
import hr.bill.spring_bill.dto.web.tenant.TenantHubAssetResponse;
import hr.bill.spring_bill.dto.web.tenant.TenantDto;
import hr.bill.spring_bill.model.TenantApiKeyEntity;
import hr.bill.spring_bill.model.TenantEntity;
import hr.bill.spring_bill.model.enums.HubAssetType;
import hr.bill.spring_bill.service.R2StorageService;
import hr.bill.spring_bill.service.TenantHubAssetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Drives {@link TenantController} over HTTP. {@link AbstractIntegrationTest} re-seeds
 * {@code TEST_TENANT} before every test, so changes made here don't leak into other ITs. */
class TenantControllerIT extends AbstractIntegrationTest {

    private static final String TENANT_URL = "/tenant/" + TEST_TENANT_ID;

    @Autowired
    private TenantApiKeyRepository tenantApiKeyRepository;

    @Autowired
    private TenantHubAssetRepository tenantHubAssetRepository;

    @Autowired
    private TenantHubAssetService tenantHubAssetService;

    @Autowired
    private R2StorageService r2StorageService;

    /** Runs before the base class unbinds the tenant; keeps uploaded templates out of other ITs' renders. */
    @AfterEach
    void removeHubAssets() {
        tenantHubAssetRepository.deleteAll(tenantHubAssetRepository.findAll());
    }

    @Test
    void uploadedHubAssetsAreStoredInR2AndServedThroughPresignedUrls() throws Exception {
        byte[] html = "<html><body>{{billNumber}} <img src=\"{{{logoSrc}}}\"></body></html>".getBytes(StandardCharsets.UTF_8);
        byte[] logo = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};

        TenantHubAssetResponse template = uploadHubAsset(HubAssetType.OUTGOING_BILL,
                new MockMultipartFile("file", "bill.html", "text/html", html));
        TenantHubAssetResponse uploadedLogo = uploadHubAsset(HubAssetType.LOGO,
                new MockMultipartFile("file", "logo.jpeg", "image/jpeg", logo));

        assertThat(template.path()).matches("tenants/" + TEST_TENANT_ID + "/hub/outgoing-bill-[0-9a-f-]{36}\\.html");
        assertThat(uploadedLogo.path()).matches("tenants/" + TEST_TENANT_ID + "/hub/logo-[0-9a-f-]{36}\\.jpg");
        assertThat(r2StorageService.download(template.path())).isEqualTo(html);

        TenantHubAssetResponse[] listed = objectMapper.readValue(mockMvc.perform(get(TENANT_URL + "/hub-asset").with(adminJwt()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray(), TenantHubAssetResponse[].class);
        assertThat(listed).containsExactlyInAnyOrder(template, uploadedLogo);

        assertThat(tenantHubAssetService.presignedUrls(HubAssetType.INGOING_BILL, HubAssetType.DEFAULT_SIGNATURE)).isEmpty();
        Map<HubAssetType, String> urls = tenantHubAssetService.presignedUrls(HubAssetType.values());
        assertThat(urls).containsOnlyKeys(HubAssetType.OUTGOING_BILL, HubAssetType.LOGO);
        assertThat(tenantHubAssetService.assetUrls(HubAssetType.INGOING_BILL, HubAssetType.LOGO))
                .satisfies(assets -> {
                    assertThat(assets.logo()).isNotNull();
                    assertThat(assets.ingoingBill()).isNull();
                    assertThat(assets.outgoingBill()).isNull();
                });
        HttpResponse<byte[]> fetched = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(urls.get(HubAssetType.LOGO))).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(fetched.statusCode()).isEqualTo(200);
        assertThat(fetched.body()).isEqualTo(logo);
        assertThat(fetched.headers().firstValue("content-type")).hasValue("image/jpeg");
    }

    @Test
    void replacingAHubAssetUsesAFreshKeyAndDeletingFallsBackToTheBundledOne() throws Exception {
        MockMultipartFile logo = new MockMultipartFile("file", "logo.png", "image/png", new byte[]{1, 2, 3});
        TenantHubAssetResponse first = uploadHubAsset(HubAssetType.LOGO, logo);
        TenantHubAssetResponse second = uploadHubAsset(HubAssetType.LOGO, logo);

        assertThat(second.path()).isNotEqualTo(first.path()).endsWith(".png");
        assertThat(tenantHubAssetRepository.findAll()).singleElement()
                .satisfies(asset -> assertThat(asset.getPath()).isEqualTo(second.path()));

        mockMvc.perform(delete(TENANT_URL + "/hub-asset/LOGO").with(adminJwt()))
                .andExpect(status().isNoContent());
        assertThat(tenantHubAssetService.presignedUrls(HubAssetType.values())).isEmpty();
        mockMvc.perform(delete(TENANT_URL + "/hub-asset/LOGO").with(adminJwt()))
                .andExpect(status().isNotFound());
    }

    @Test
    void hubAssetWithTheWrongContentTypeIsRejected() throws Exception {
        mockMvc.perform(hubAssetUpload(HubAssetType.OUTGOING_BILL,
                        new MockMultipartFile("file", "logo.png", "image/png", new byte[]{1})))
                .andExpect(status().isBadRequest());
        mockMvc.perform(hubAssetUpload(HubAssetType.LOGO,
                        new MockMultipartFile("file", "bill.html", "text/html", "<html></html>".getBytes())))
                .andExpect(status().isBadRequest());
        assertThat(tenantHubAssetRepository.findAll()).isEmpty();
    }

    private TenantHubAssetResponse uploadHubAsset(HubAssetType assetType, MockMultipartFile file) throws Exception {
        return objectMapper.readValue(mockMvc.perform(hubAssetUpload(assetType, file))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray(), TenantHubAssetResponse.class);
    }

    private MockMultipartHttpServletRequestBuilder hubAssetUpload(HubAssetType assetType, MockMultipartFile file) {
        MockMultipartHttpServletRequestBuilder builder = multipart(TENANT_URL + "/hub-asset/" + assetType);
        builder.with(request -> {
            request.setMethod("PUT");
            return request;
        });
        return (MockMultipartHttpServletRequestBuilder) builder.file(file).with(adminJwt());
    }

    @Test
    void returnsSeededTenant() throws Exception {
        TenantDto tenant = objectMapper.readValue(mockMvc.perform(get(TENANT_URL).with(adminJwt()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray(), TenantDto.class);

        assertThat(tenant.id()).isEqualTo(TEST_TENANT_ID);
        assertThat(tenant).usingRecursiveComparison().ignoringFields("id").isEqualTo(TEST_TENANT);
    }

    @Test
    void postCreatesANewTenantWithAGeneratedId() throws Exception {
        TenantDto request = TenantDto.builder()
                .oib(TEST_TENANT.oib())
                .name("New Tenant d.o.o.")
                .street(TEST_TENANT.street())
                .city(TEST_TENANT.city())
                .postalZone(TEST_TENANT.postalZone())
                .countryCode(TEST_TENANT.countryCode())
                .contactOib(TEST_TENANT.contactOib())
                .contactName(TEST_TENANT.contactName())
                .iban(TEST_TENANT.iban())
                .build();

        TenantDto response = objectMapper.readValue(mockMvc.perform(post("/tenant").with(adminJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsByteArray(), TenantDto.class);

        assertThat(response.id()).isNotNull().isNotEqualTo(TEST_TENANT_ID);
        assertThat(response).usingRecursiveComparison().ignoringFields("id").isEqualTo(request);
        assertThat(tenantRepository.findById(response.id())).get()
                .extracting(TenantEntity::getName).isEqualTo("New Tenant d.o.o.");
        tenantRepository.deleteById(response.id());
    }

    @Test
    void putUpdatesTheTenant() throws Exception {
        TenantDto updated = TenantDto.builder()
                .oib(TEST_TENANT.oib())
                .name("Renamed d.o.o.")
                .street("New Street 2")
                .city("Split")
                .postalZone("21000")
                .countryCode("HR")
                .contactOib(TEST_TENANT.contactOib())
                .contactName("New Contact")
                .iban(TEST_TENANT.iban())
                .build();

        TenantDto response = objectMapper.readValue(mockMvc.perform(put(TENANT_URL).with(adminJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updated)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray(), TenantDto.class);

        assertThat(response.id()).isEqualTo(TEST_TENANT_ID);
        assertThat(response).usingRecursiveComparison().ignoringFields("id").isEqualTo(updated);
        assertThat(tenantRepository.findById(TEST_TENANT_ID)).get()
                .extracting(TenantEntity::getName).isEqualTo("Renamed d.o.o.");
    }

    @Test
    void putUnknownTenantIsNotFound() throws Exception {
        mockMvc.perform(put("/tenant/" + UUID.randomUUID()).with(adminJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(TEST_TENANT)))
                .andExpect(status().isNotFound());
    }

    @Test
    void postRejectsBlankRequiredFields() throws Exception {
        TenantDto invalid = TenantDto.builder().oib("").build();

        mockMvc.perform(post("/tenant").with(adminJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void nonAdminIsForbidden() throws Exception {
        mockMvc.perform(get(TENANT_URL).with(jwt())).andExpect(status().isForbidden());
        mockMvc.perform(put(TENANT_URL + "/api-key").with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        mockMvc.perform(get(TENANT_URL)).andExpect(status().isUnauthorized());
    }

    /**
     * The tenant must be bound from the path before the request's Hibernate session opens (open-in-view),
     * not just inside the controller; otherwise rows get stamped with whatever tenant the thread had
     * (NO_TENANT in a real request). Binding another tenant on the test thread stands in for that.
     */
    @Test
    void putApiKeysUsesThePathTenantEvenWhenAnotherIsBound() throws Exception {
        TenantContext.runAs(UUID.randomUUID(), () -> {
            try {
                mockMvc.perform(put(TENANT_URL + "/api-key").with(adminJwt())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"eposlovanjeApiKey\":\"path-tenant-key\"}"))
                        .andExpect(status().isNoContent());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });

        assertThat(tenantApiKeyRepository.findFirstBy()).get()
                .extracting(TenantApiKeyEntity::getEposlovanjeApiKey).isEqualTo("path-tenant-key");
    }

    @Test
    void putApiKeysReplacesTheTenantsKeys() throws Exception {
        mockMvc.perform(put(TENANT_URL + "/api-key").with(adminJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eposlovanjeApiKey\":\"rotated-key\"}"))
                .andExpect(status().isNoContent());

        assertThat(tenantApiKeyRepository.findFirstBy()).get().satisfies(keys -> {
            assertThat(keys.getEposlovanjeApiKey()).isEqualTo("rotated-key");
            assertThat(keys.getF1WebApiKey()).isNull();
        });
        assertThat(tenantApiKeyRepository.count()).isEqualTo(1);
    }
}
