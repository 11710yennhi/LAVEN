package iuh.fit.laven.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import iuh.fit.laven.controller.ProductController;
import iuh.fit.laven.exception.GlobalExceptionHandler;
import iuh.fit.laven.model.Category;
import iuh.fit.laven.model.Product;
import iuh.fit.laven.repository.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DataJpaTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:product_create;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.hibernate.naming.physical-strategy=org.hibernate.boot.model.naming.PhysicalNamingStrategyStandardImpl",
    "spring.jpa.show-sql=false"
}, showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = ProductCreateIntegrationTest.Config.class)
class ProductCreateIntegrationTest {
    @Configuration
    @EntityScan(basePackageClasses = Product.class)
    @EnableJpaRepositories(basePackageClasses = ProductRepository.class)
    @Import(ProductService.class)
    static class Config {}

    @Autowired EntityManager em;
    @Autowired ProductService service;
    @Autowired ProductRepository products;
    @Autowired ProductImageRepository images;
    @Autowired ColorStockRepository stocks;
    private MockMvc mvc;
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void setUp() {
        em.persist(new Category("CAT001", "Vali", "Vali keo du lich", 20_000, true));
        em.persist(new Category("CAT002", "Tui xach", "Danh muc ngung kinh doanh", 0, false));
        em.flush();
        var imageService = new ProductImageService(images, products,
            mock(ProductImageCloudinaryService.class), event -> {});
        var controller = new ProductController(service, imageService, mock(UserEventService.class),
            mock(PromotionService.class), stocks, mock(CatalogRepository.class));
        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private Map<String, Object> valid(String code) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("productName", "TEST-TV1-" + code + "-29112026");
        body.put("category", Map.of("categoryId", "CAT001"));
        body.put("brand", "LAVEN");
        body.put("origin", "Việt Nam");
        body.put("material", "Nhựa ABS");
        body.put("description", "Vali dùng để kiểm thử chức năng thêm sản phẩm.");
        body.put("maxQuantityPerOrder", 5);
        body.put("status", false);
        body.put("stopSellingReason", "Sản phẩm phục vụ kiểm thử chức năng thêm");
        return body;
    }

    private Product createAndReload(Map<String, Object> body) throws Exception {
        long before = products.count();
        var response = mvc.perform(post("/api/staff/products").contentType("application/json")
                .content(json.writeValueAsString(body)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("productId").isNotEmpty())
            .andExpect(jsonPath("categoryId").value("CAT001"))
            .andExpect(jsonPath("productName").value(body.get("productName")))
            .andReturn().getResponse();
        String id = json.readTree(response.getContentAsString()).get("productId").asText();
        assertTrue(id.matches("PRO\\d{16}"), "System must generate the product ID");
        em.flush();
        em.clear();
        assertEquals(before + 1, products.count());
        Product saved = products.findById(id).orElseThrow();
        assertEquals(body.get("productName"), saved.getProductName());
        assertEquals("LAVEN", saved.getBrand());
        assertEquals("Việt Nam", saved.getOrigin());
        assertEquals("Nhựa ABS", saved.getMaterial());
        assertEquals("CAT001", saved.getCategory().getCategoryId());
        assertEquals(body.get("description"), saved.getDescription());
        assertFalse(saved.isStatus());
        assertEquals(body.get("stopSellingReason"), saved.getStopSellingReason());
        return saved;
    }

    @Test @DisplayName("ADD02 - Valid product is persisted and can be reloaded")
    void add02_validProduct() throws Exception {
        assertEquals(5, createAndReload(valid("ADD02")).getMaxQuantityPerOrder());
    }

    @Test @DisplayName("ADD12 - Minimum purchase limit 1 is persisted")
    void add12_minimumQuantity() throws Exception {
        var body = valid("ADD12");
        body.put("maxQuantityPerOrder", 1);
        assertEquals(1, createAndReload(body).getMaxQuantityPerOrder());
    }

    @Test @DisplayName("ADD13 - Omitted purchase limit defaults to 5 at API")
    void add13_defaultQuantity() throws Exception {
        var body = valid("ADD13");
        body.remove("maxQuantityPerOrder");
        assertEquals(5, createAndReload(body).getMaxQuantityPerOrder());
    }

    @Test @DisplayName("ADD14 - Image is optional when creating a product")
    void add14_noImage() throws Exception {
        Product saved = createAndReload(valid("ADD14"));
        assertNull(saved.getCoverImageId());
        assertTrue(images.findByProductProductIdOrderByProductImageIdAsc(saved.getProductId()).isEmpty());
    }

    static Stream<Arguments> invalidRequests() {
        return Stream.of(
            Arguments.of("ADD03", "productName", "", 400),
            Arguments.of("ADD04", "category", null, 400),
            Arguments.of("ADD05", "brand", "", 400),
            Arguments.of("ADD06", "origin", "", 400),
            Arguments.of("ADD07", "material", "", 400),
            Arguments.of("ADD08", "productName", "   ", 400),
            Arguments.of("ADD09", "maxQuantityPerOrder", 0, 400),
            Arguments.of("ADD10", "maxQuantityPerOrder", -1, 400),
            Arguments.of("ADD11", "maxQuantityPerOrder", 1.5, 400),
            Arguments.of("ADD15", "stopSellingReason", "", 400),
            Arguments.of("ADD16", "stopSellingReason", "A".repeat(501), 400),
            Arguments.of("EXTRA01", "category", Map.of("categoryId", "CAT999"), 404),
            Arguments.of("EXTRA02", "category", Map.of("categoryId", "CAT002"), 400),
            Arguments.of("EXTRA03", "productId", "PRO2026112900000001", 400),
            Arguments.of("EXTRA04", "maxQuantityPerOrder", null, 400),
            Arguments.of("EXTRA05", "stopSellingReason", "   ", 400)
        );
    }

    @ParameterizedTest(name = "{0}: {1}={2} -> HTTP {3}; no product persisted")
    @MethodSource("invalidRequests")
    void rejectInvalidProduct(String code, String field, Object value, int expectedStatus) throws Exception {
        long before = products.count();
        var body = valid(code);
        body.put(field, value);
        var response = mvc.perform(post("/api/staff/products").contentType("application/json")
            .content(json.writeValueAsString(body))).andReturn().getResponse();
        // Check storage even when the status assertion fails, so a false success is recorded.
        long after = products.count();
        assertAll(
            () -> assertEquals(expectedStatus, response.getStatus(), response.getContentAsString()),
            () -> assertEquals(before, after, "Invalid input must not create a product")
        );
    }
}
