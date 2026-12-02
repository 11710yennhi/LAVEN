package iuh.fit.laven.repository;

import iuh.fit.laven.dto.request.CatalogFilter;
import iuh.fit.laven.model.*;
import iuh.fit.laven.model.enums.*;
import iuh.fit.laven.model.id.ColorStockId;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:query_optimization;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.hibernate.naming.physical-strategy=org.hibernate.boot.model.naming.PhysicalNamingStrategyStandardImpl",
    "spring.jpa.properties.hibernate.generate_statistics=true", "spring.jpa.show-sql=false",
    "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"
}, showSql = false)
@org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase(replace = org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = QueryOptimizationTest.Config.class)
class QueryOptimizationTest {
    @Configuration
    @EntityScan(basePackageClasses = Product.class)
    @EnableJpaRepositories(basePackageClasses = ProductRepository.class)
    @Import({iuh.fit.laven.service.UserEventService.class, iuh.fit.laven.service.CatalogService.class, iuh.fit.laven.service.ProductImageService.class})
    static class Config {}

    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired iuh.fit.laven.service.CatalogService catalog;
    @org.springframework.test.context.bean.override.mockito.MockitoBean iuh.fit.laven.service.ProductImageCloudinaryService cloudinary;
    @Autowired ProductRepository products;
    @Autowired ColorStockRepository stocks;
    @Autowired VariantRepository variants;
    @Autowired OrderRepository orders;
    Category category;
    Product product;

    @BeforeEach void seed() {
        category = new Category("CAT001", "Vali", "", 20_000, true);
        em.persist(category);
        product = product("PRO001", category, "Alpha", true);
        var small = variant("VAR001", product, "S", 100_000);
        var large = variant("VAR002", product, "L", 300_000);
        stock(small, "#FF0000");
        stock(large, "#000000");
        em.flush();
    }

    @Test void filtersSizeColorAndPriceOnTheSameVariant() {
        assertEquals(0, catalog.search(filter(List.of("S"), List.of("#000000"), null, null, null, null, 0, 20)).total());
        assertEquals(1, catalog.search(filter(List.of("S"), List.of("#FF0000"), null, null, null, null, 0, 20)).total());
        assertEquals(0, catalog.search(filter(List.of("S"), null, 400_000, null, null, null, 0, 20)).total());
        assertEquals(0, products.search(null, null, null, null, null, null, null, "S", "#000000", null, false).size());
    }

    @Test void paginationHasStableOrderAndAccurateCount() {
        product("PRO002", category, "Beta", true);
        product("PRO003", category, "Beta", true);
        em.flush();
        var first = catalog.search(filter(null, null, null, null, null, null, 0, 2));
        var second = catalog.search(filter(null, null, null, null, null, null, 1, 2));
        assertEquals(3, first.total());
        assertEquals(List.of("PRO003", "PRO002"), first.items().stream().map(iuh.fit.laven.service.CatalogService.Item::productId).toList());
        assertEquals(1, first.nextPage());
        assertEquals(List.of("PRO001"), second.items().stream().map(iuh.fit.laven.service.CatalogService.Item::productId).toList());
        assertNull(second.nextPage());
    }

    @Test void promotionsRespectScopeCapsAndFinalPriceOrdering() {
        var other = product("PRO002", category, "Beta", true);
        variant("VAR003", other, "S", 110_000);
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var percent = new Promotion("PRM2026112800000001", "Giảm phần trăm", null, PromotionApplyType.PRODUCT,
            null, DiscountType.PERCENT, 50, 0, 30_000, today.minusDays(1), today.plusDays(1), true, null, null);
        em.persist(percent);
        em.persist(new PromotionBrand(percent, "Alpha"));
        em.persist(new PromotionCategory(percent, category));
        var fixed = new Promotion("PRM2026112800000002", "Giảm tiền", null, PromotionApplyType.PRODUCT,
            null, DiscountType.FIXED_AMOUNT, 100_000, 0, 0, today.minusDays(1), today.plusDays(1), true, null, null);
        em.persist(fixed);
        em.persist(new PromotionProduct(fixed, other));
        em.flush();
        var result = catalog.search(filter(null, null, null, null, true, "price_asc", 0, 20));
        assertEquals(List.of("PRO002", "PRO001"), result.items().stream().map(iuh.fit.laven.service.CatalogService.Item::productId).toList());
        assertEquals(86_000, result.items().getFirst().finalPrice());
        assertEquals(142_000, result.items().getLast().finalPrice());
        assertEquals(172_000, result.items().getLast().minSalePrice());
    }

    @Test void optionsAndPublicVariantsExcludeInactiveProductsAndCategories() {
        var inactiveCategory = new Category("CAT002", "Ẩn", "", 0, false);
        em.persist(inactiveCategory);
        variant("VAR003", product("PRO002", inactiveCategory, "Hidden category", true), "HIDDEN1", 100_000);
        variant("VAR004", product("PRO003", category, "Hidden product", false), "HIDDEN2", 100_000);
        em.flush(); em.clear();
        var options = catalog.filterOptions();
        assertEquals(List.of("Alpha"), options.get("brands"));
        assertEquals(List.of("L", "S"), options.get("sizes"));
        assertEquals(458_000L, options.get("maxCatalogPrice"));
        assertEquals(2, variants.search(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, false).size());
        assertEquals(4, variants.search(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, true).size());
    }

    @Test void stockColorsAndAdminCategoriesDoNotGenerateNPlusOne() {
        for (int i = 2; i <= 5; i++) {
            var c = new Category("CAT00" + i, "Danh mục " + i, "", 0, true);
            em.persist(c);
            var p = product("PRO00" + i, c, "Brand", true);
            stock(variant("VAR00" + (i + 1), p, "S", 100_000), String.format("#%06X", i));
        }
        em.flush(); em.clear();
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        var stockRows = stocks.search(null, null, null, null, null, null, null, null, true);
        stockRows.forEach(s -> assertNotNull(s.getColor().getName()));
        assertEquals(1, stats.getPrepareStatementCount());
        em.clear(); stats.clear();
        var page = products.searchStaffPage(null, null, null, null, null, false, 5, PageRequest.of(0, 3));
        page.forEach(p -> assertNotNull(p.getCategory().getCategoryName()));
        assertEquals(2, stats.getPrepareStatementCount());
        assertEquals(5, page.getTotalElements());
    }

    @Test void recentOrdersAggregateWithoutHydratingEntities() {
        seedOrders(10);
        em.clear();
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        var recent = orders.findRecentSummaries(PageRequest.of(0, 8));
        assertEquals(8, recent.size());
        assertEquals("ORD0000000000000009", recent.getFirst().getOrderId());
        assertEquals(3, recent.getFirst().getItemCount());
        assertEquals(1, stats.getPrepareStatementCount());
        assertEquals(0, stats.getEntityLoadCount());
    }

    @Test void salesProjectionPreservesTotalsWithoutLoadingOrders() {
        seedOrders(2);
        em.clear();
        var images = org.mockito.Mockito.mock(iuh.fit.laven.service.ProductImageService.class);
        org.mockito.Mockito.when(images.findCoverUrls(org.mockito.ArgumentMatchers.anyList())).thenReturn(java.util.Map.of());
        var service = new iuh.fit.laven.service.DashboardSalesService(em, images);
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        var result = service.getSales(iuh.fit.laven.service.DashboardSalesService.Period.DAYS_7);
        assertEquals(2, result.orderCount());
        assertEquals(1_032_000, result.netRevenue());
        assertEquals(516_000, result.averageOrderValue());
        assertEquals(6, result.bestSellers().getFirst().netQuantity());
        assertEquals(1_032_000, result.categories().getFirst().netRevenue());
        assertEquals(2, stats.getPrepareStatementCount());
        assertEquals(0, stats.getEntityLoadCount());
    }

    @Test void activePromotionScopesLoadInFourQueriesRegardlessOfPromotionCount() {
        var today = LocalDate.now();
        for (int i = 1; i <= 3; i++) {
            var promo = new Promotion("PRM202611280000000" + i, "Ưu đãi " + i, null, PromotionApplyType.PRODUCT,
                null, DiscountType.PERCENT, 10, 0, 0, today.minusDays(1), today.plusDays(1), true, null, null);
            em.persist(promo);
            em.persist(new PromotionBrand(promo, "Alpha"));
            em.persist(new PromotionCategory(promo, category));
            em.persist(new PromotionProduct(promo, product));
        }
        em.flush(); em.clear();
        var service = new iuh.fit.laven.service.PromotionService(
            emBean(PromotionRepository.class), emBean(PromotionBrandRepository.class), emBean(PromotionCategoryRepository.class),
            emBean(PromotionProductRepository.class), emBean(CategoryRepository.class), products,
            org.mockito.Mockito.mock(iuh.fit.laven.service.EmailService.class), orders);
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics(); stats.clear();
        var active = service.loadActiveProductPromotions();
        assertEquals(3, active.size());
        assertTrue(active.stream().allMatch(p -> p.brands().contains("alpha") && p.categoryIds().contains("CAT001") && p.productIds().contains("PRO001")));
        assertEquals(4, stats.getPrepareStatementCount());
    }

    @Autowired org.springframework.context.ApplicationContext context;
    private <T> T emBean(Class<T> type) { return context.getBean(type); }

    private void seedOrders(int count) {
        var now = java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        jdbc.update("INSERT INTO users(userId,email,phone,passwordHash,fullName,role,status,dateOfBirth,pendingLock,failedLoginAttempts) VALUES (?,?,?,?,?,?,?,?,?,?)",
            "USR2026112800000001", "test@gmail.com", "0900000000", "hash", "Khách", "CUSTOMER", true, java.sql.Date.valueOf("2000-01-01"), false, 0);
        for (int i = 0; i < count; i++) {
            String id = String.format("ORD%016d", i);
            jdbc.update("INSERT INTO orders(orderId,customerId,receiverName,receiverPhone,receiverAddressLine,receiverWard,receiverCity,productTotal,shippingFee,orderDiscount,shippingDiscount,discountAmount,totalAmount,orderStatus,paymentMethod,paymentStatus,createdAt,finalizedAt) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, "USR2026112800000001", "Khách", "0900000000", "Đường", "Phường", "Thành phố", 516000, 0, 0, 0, 0, 516000,
                "COMPLETED", "COD", "PAID", now.minusMinutes(count - i), now.minusMinutes(count - i));
            jdbc.update("INSERT INTO order_details(orderId,variantId,colorId,quantity,unitPrice,subtotal) VALUES (?,?,?,?,?,?)",
                id, "VAR001", "#FF0000", 3, 172000, 516000);
        }
    }

    @Test void publicPageBindsRepeatedFiltersAndReturnsOnlyRequestedPage() throws Exception {
        var imageService = org.mockito.Mockito.mock(iuh.fit.laven.service.ProductImageService.class);
        org.mockito.Mockito.when(imageService.findCoverUrls(org.mockito.ArgumentMatchers.anyList())).thenReturn(java.util.Map.of());
        var service = new iuh.fit.laven.service.ProductService(products, emBean(CategoryRepository.class), variants, stocks);
        var controller = new iuh.fit.laven.controller.ProductController(service, imageService,
            org.mockito.Mockito.mock(iuh.fit.laven.service.UserEventService.class),
            org.mockito.Mockito.mock(iuh.fit.laven.service.PromotionService.class), stocks, catalog);
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/public/products/page")
                .param("sizes", "S", "L").param("colorIds", "#FF0000").param("pageSize", "1"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.total").value(1))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.products.length()").value(1))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.products[0].productId").value("PRO001"));
    }

    @Test void legacyPriceSearchAlsoKeepsSizeAndColorOnTheMatchingVariant() {
        var service = new iuh.fit.laven.service.ProductService(products, emBean(CategoryRepository.class), variants, stocks);
        assertTrue(service.search(null, null, null, null, null, null, null, "S", "#FF0000",
            400_000, null, null, null, null, true).isEmpty());
        assertEquals(1, service.search(null, null, null, null, null, null, null, "L", "#000000",
            400_000, null, null, null, null, true).size());
    }

    @Test void shipCostPayloadWithCityPassesValidationAndPreservesProvince() throws Exception {
        em.persist(new ShipCost(79, "Hồ Chí Minh", 30_000)); em.flush();
        var service = new iuh.fit.laven.service.ShipCostService(emBean(ShipCostRepository.class));
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
            new iuh.fit.laven.controller.ShipCostController(service)).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/staff/ship-costs/79")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"city\":\"Hồ Chí Minh\",\"priceShip\":35000}"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.priceShip").value(35000))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.city").value("Hồ Chí Minh"));
    }

    @Test void salesProjectionSubtractsOnlyCountedReturns() {
        seedOrders(2);
        var now = java.time.LocalDateTime.now();
        jdbc.update("INSERT INTO return_records(orderId,returnType,returnReason,status,returnShippingCost,refundAmount,createdAt) VALUES (?,?,?,?,?,?,?)",
            "ORD0000000000000000", "CUSTOMER_RETURN", "OTHER", "RECEIVED", 0, 172000, now);
        jdbc.update("INSERT INTO return_items(orderId,variantId,colorId,quantity,damagedQuantity) VALUES (?,?,?,?,?)",
            "ORD0000000000000000", "VAR001", "#FF0000", 1, 0);
        jdbc.update("INSERT INTO return_records(orderId,returnType,returnReason,status,returnShippingCost,refundAmount,createdAt) VALUES (?,?,?,?,?,?,?)",
            "ORD0000000000000001", "CUSTOMER_RETURN", "OTHER", "REQUESTED", 0, 172000, now);
        em.clear();
        var images = org.mockito.Mockito.mock(iuh.fit.laven.service.ProductImageService.class);
        org.mockito.Mockito.when(images.findCoverUrls(org.mockito.ArgumentMatchers.anyList())).thenReturn(java.util.Map.of());
        var result = new iuh.fit.laven.service.DashboardSalesService(em, images)
            .getSales(iuh.fit.laven.service.DashboardSalesService.Period.DAYS_7);
        assertEquals(860000, result.netRevenue());
        assertEquals(5, result.bestSellers().getFirst().netQuantity());
        assertEquals(860000, result.categories().getFirst().netRevenue());
    }

    @Test void rejectsInvalidPagingAndPriceRanges() {
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> catalog.search(filter(null, null, null, null, null, null, -1, 20)));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> catalog.search(filter(null, null, 400_000, 100_000, null, null, 0, 20)));
    }

    @Test void monthlyDashboardAggregateMatchesExistingRefundRulesInOneQuery() {
        seedOrders(3);
        var month = java.time.YearMonth.of(2026, 1);
        jdbc.update("UPDATE orders SET finalizedAt = ? WHERE orderId = ?",
            month.atDay(1).atStartOfDay(), "ORD0000000000000000");
        jdbc.update("UPDATE orders SET finalizedAt = ? WHERE orderId = ?",
            month.minusMonths(1).atEndOfMonth().atTime(23, 59), "ORD0000000000000001");
        jdbc.update("UPDATE orders SET finalizedAt = ? WHERE orderId = ?",
            month.plusMonths(1).atDay(1).atStartOfDay(), "ORD0000000000000002");
        jdbc.update("INSERT INTO return_records(orderId,returnType,returnReason,status,returnShippingCost,refundAmount,createdAt) VALUES (?,?,?,?,?,?,?)",
            "ORD0000000000000000", "CUSTOMER_RETURN", "OTHER", "RECEIVED", 0, 172000, month.atDay(2).atStartOfDay());
        em.clear();
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        var result = orders.summarizeFinalizedMonths(month.minusMonths(5).atDay(1).atStartOfDay(),
            month.plusMonths(1).atDay(1).atStartOfDay());
        assertEquals(1, stats.getPrepareStatementCount());
        assertEquals(2, result.size());
        var amounts = result.stream().collect(java.util.stream.Collectors.toMap(
            row -> java.time.YearMonth.of(row.getYear(), row.getMonth()), row -> row.getAmount()));
        assertEquals(344000L, amounts.get(month));
        assertEquals(516000L, amounts.get(month.minusMonths(1)));
        for (var row : result) {
            var key = java.time.YearMonth.of(row.getYear(), row.getMonth());
            var legacy = orders.summarizeFinalizedOrders(key.atDay(1).atStartOfDay(), key.plusMonths(1).atDay(1).atStartOfDay());
            assertEquals(legacy.getAmount(), row.getAmount());
            assertEquals(legacy.getOrders(), row.getOrders());
        }
    }

    @Test void compactDashboardSkipsDetailsAndKeepsSixMonthsAndVisibleTotals() {
        seedOrders(2);
        em.clear();
        var users = org.mockito.Mockito.mock(UserRepository.class);
        var images = org.mockito.Mockito.mock(iuh.fit.laven.service.ProductImageService.class);
        var service = new iuh.fit.laven.service.DashboardService(orders, users,
            emBean(ReturnRecordRepository.class), stocks, images);
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        var compact = service.getDashboard(false);
        assertEquals(7, stats.getPrepareStatementCount());
        org.mockito.Mockito.verifyNoInteractions(users, images);
        assertEquals(6, compact.revenue().size());
        assertTrue(compact.revenue().subList(0, 5).stream().allMatch(row -> row.revenue() == 0 && row.orders() == 0));
        assertEquals(1032000L, compact.month().revenue());
        assertEquals(2L, compact.month().orders());
        assertTrue(compact.recentOrders().isEmpty());
        assertTrue(compact.lowStock().isEmpty());
        org.mockito.Mockito.when(images.findCoverUrls(org.mockito.ArgumentMatchers.anyList())).thenReturn(java.util.Map.of());
        var full = service.getDashboard();
        assertEquals(2, full.recentOrders().size());
        assertEquals(full.todo(), compact.todo());
        assertEquals(full.today().orders(), compact.today().orders());
        assertEquals(full.month(), compact.month());
        assertEquals(full.revenue(), compact.revenue());
        assertEquals(full.lowStockCount(), compact.lowStockCount());
    }
    @Test void catalogNativeQueriesBindMultipleValuesAndEscapeLiteralKeywords() {
        product.setProductName("Vali 50%_! mới");
        em.flush(); em.clear();
        var selected = new CatalogFilter("50%_!", List.of("CAT001", "CAT999"),
            List.of(" ALPHA ", "other"), List.of(" NHỰA "), List.of("S", "L"),
            List.of("#FF0000", "#000000"), null, null, null, null,
            100_000, 500_000, null, null, "newest", 0, 20, null);
        var result = catalog.search(selected);
        assertEquals(1, result.total());
        assertEquals("PRO001", result.items().getFirst().productId());
        assertEquals(172_000, result.items().getFirst().minSalePrice());
        assertEquals(458_000, result.items().getFirst().maxSalePrice());
        assertEquals(0, catalog.search(new CatalogFilter("missing%_!", null, null, null,
            null, null, null, null, null, null, null, null, null, null, null, 0, 20, null)).total());
    }

    @Test void catalogSortsAndPagesNullPricesWithoutLoadingEntities() {
        var cheap = product("PRO002", category, "Beta", true);
        variant("VAR003", cheap, "S", 50_000);
        product("PRO003", category, "Upcoming", true);
        em.flush(); em.clear();
        for (String sort : List.of("price_asc", "price_desc", "discount", "discount_percent", "newest")) {
            var page = catalog.search(filter(null, null, null, null, null, sort, 0, 1));
            assertEquals(3, page.total());
            assertEquals(1, page.nextPage());
            assertEquals(1, page.items().size());
            assertEquals(switch (sort) {
                case "price_asc", "discount_percent" -> "PRO002";
                case "price_desc" -> "PRO001";
                default -> "PRO003";
            }, page.items().getFirst().productId());
            var beyond = catalog.search(filter(null, null, null, null, null, sort, 5, 1));
            assertEquals(3, beyond.total());
            assertTrue(beyond.items().isEmpty());
            assertNull(beyond.nextPage());
        }
        var upcoming = catalog.search(new CatalogFilter(null, null, null, null, null, null,
            null, null, null, null, null, null, null, null, "newest", 0, 20, true));
        assertEquals(List.of("PRO003", "PRO002"), upcoming.items().stream().map(iuh.fit.laven.service.CatalogService.Item::productId).toList());
        assertNull(upcoming.items().getFirst().minSalePrice());
        assertNull(upcoming.items().getFirst().maxSalePrice());
        assertNull(upcoming.items().getFirst().finalPrice());
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        catalog.search(filter(null, null, null, null, null, "newest", 0, 20));
        assertEquals(3, stats.getPrepareStatementCount());
        assertEquals(0, stats.getEntityLoadCount());
        for (int i = 4; i <= 8; i++) product("PRO00" + i, category, "More", true);
        em.flush(); em.clear(); stats.clear();
        catalog.search(filter(null, null, null, null, null, "newest", 0, 20));
        assertEquals(3, stats.getPrepareStatementCount());
        assertEquals(0, stats.getEntityLoadCount());
        stats.clear();
        catalog.search(filter(null, null, null, null, null, "price_asc", 0, 20));
        assertEquals(2, stats.getPrepareStatementCount());
        assertEquals(0, stats.getEntityLoadCount());
    }

    @Test void catalogPromotionPercentageFilterAndOptionsKeepTheirShapes() {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var promo = new Promotion("PRM2026112800000099", "Giảm 50%", null, PromotionApplyType.PRODUCT,
            null, DiscountType.PERCENT, 50, 0, 0, today.minusDays(1), today.plusDays(1), true, null, null);
        em.persist(promo); em.persist(new PromotionProduct(promo, product));
        em.flush(); em.clear();
        for (String sort : List.of("newest", "price_asc", "price_desc", "discount", "discount_percent")) {
            var matching = catalog.search(new CatalogFilter(null, null, null, null, null, null,
                null, null, null, null, null, null, true, 50, sort, 0, 1, null));
            assertEquals(1, matching.total());
            assertEquals(86_000, matching.items().getFirst().finalPrice());
            assertNull(matching.nextPage());
        }
        assertEquals(0, catalog.search(new CatalogFilter(null, null, null, null, null, null,
            null, null, null, null, null, null, true, 51, "discount", 0, 20, null)).total());
        var options = catalog.filterOptions();
        assertEquals(java.util.Set.of("brands", "materials", "warranties", "waterResistances", "wheels",
            "zippers", "sizes", "brandCategories", "colors", "maxCatalogPrice"), options.keySet());
        assertEquals(List.of(java.util.Map.of("brand", "Alpha", "categories", java.util.Set.of("Vali"))), options.get("brandCategories"));
        assertEquals(List.of(java.util.Map.of("colorId", "#000000", "name", "Màu #000000"),
            java.util.Map.of("colorId", "#FF0000", "name", "Màu #FF0000")), options.get("colors"));
        assertTrue(((List<?>) options.get("warranties")).isEmpty());
        assertEquals(458_000L, options.get("maxCatalogPrice"));
    }

    @Test void publicCatalogPageLoadsRelationsInBatchesWithoutNPlusOne() {
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        for (int count : List.of(2, 7)) {
            for (int i = (count == 2 ? 2 : 3); i <= count; i++) {
                var c = new Category("CAT0" + String.format("%02d", i), "Loại " + i, "", 0, true);
                em.persist(c);
                var p = product("PRO00" + i, c, "LAVEN", true);
                stock(variant("VAR00" + (i + 1), p, "S", 100_000), "#FF0000");
            }
            em.flush(); em.clear(); stats.clear();
            var result = catalog.publicPage(filter(null, null, null, null, null, "newest", 0, 20));
            assertEquals(count, result.total());
            assertEquals(count, result.products().size());
            assertEquals(6, stats.getPrepareStatementCount());
            var firstId = result.products().getFirst().getProductId();
            assertEquals("PRO00" + count, firstId);
            // Force JSON serialization too, so lazy reads outside page assembly are counted.
            assertDoesNotThrow(() -> new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(result));
            assertEquals(6, stats.getPrepareStatementCount());
        }
    }

    @Test void allCatalogListFiltersAndEmptyListsHaveTheSameMeaningAsBefore() {
        product.setWarranty("12 tháng"); product.setWaterResistance("IPX4");
        product.setWheel("4 bánh"); product.setZipper("YKK");
        em.flush(); em.clear();
        var all = new CatalogFilter(null, List.of("CAT001"), List.of(" ALPHA "), List.of(" NHỰA "),
            List.of(" S ", "L"), List.of("#FF0000", "#000000"), List.of("12 THÁNG"), List.of("ipx4"), List.of("4 BÁNH"), List.of(" ykk "),
            100_000, 500_000, false, 0, "newest", 0, 20, false);
        assertEquals(1, catalog.search(all).total());
        assertEquals(1, catalog.search(new CatalogFilter(null, List.of(), List.of(), List.of(), List.of(), List.of(),
            List.of(), List.of(), List.of(), List.of(), null, null, null, null, null, 0, 20, null)).total());
        assertEquals(0, catalog.search(new CatalogFilter(null, List.of(""), null, null, null, null,
            null, null, null, null, null, null, null, null, null, 0, 20, null)).total());
    }


    @Test void staffStatusUsesCategoryWithoutOverwritingIndividualStatus() {
        var stopped = product("PRO002", category, "Alpha", false);
        stopped.setStopSellingReason("Hang loi");
        var inactive = new Category("CAT002", "Inactive", "", 0, false);
        em.persist(inactive);
        product("PRO003", inactive, "Beta", true);
        product("PRO004", inactive, "Beta", false);
        for (int i = 5; i <= 16; i++) product("PRO" + String.format("%03d", i), inactive, "Beta", true);
        em.flush();
        assertEquals(1, products.searchStaffPage(null, null, true, null, null, false, 5, PageRequest.of(0, 10)).getTotalElements());
        var first = products.searchStaffPage(null, null, false, null, null, false, 5, PageRequest.of(0, 10));
        var second = products.searchStaffPage(null, null, false, null, null, false, 5, PageRequest.of(1, 10));
        assertEquals(15, first.getTotalElements());
        assertEquals(10, first.getNumberOfElements());
        assertEquals(5, second.getNumberOfElements());
        assertEquals(15, products.search(null, null, null, null, null, null, null, null, null, false, true).size());
        category.setStatus(false);
        em.flush();
        assertEquals(0, products.searchStaffPage(null, "CAT001", true, null, null, false, 5, PageRequest.of(0, 10)).getTotalElements());
        assertEquals(2, products.searchStaffPage(null, "CAT001", false, null, null, false, 5, PageRequest.of(0, 10)).getTotalElements());
        assertTrue(product.isStatus());
        assertFalse(stopped.isStatus());
        category.setStatus(true);
        em.flush();
        assertEquals(1, products.searchStaffPage(null, "CAT001", true, null, null, false, 5, PageRequest.of(0, 10)).getTotalElements());
        assertFalse(stopped.isStatus());
        assertEquals("Hang loi", stopped.getStopSellingReason());
        var response = new iuh.fit.laven.dto.response.StaffProductResponse(product, new iuh.fit.laven.dto.response.SalePriceRange(null, null));
        assertTrue(response.isStatus());
        assertTrue(response.isCategoryStatus());
    }

    @Test void inactiveCategoryDoesNotHaveComingSoonProducts() {
        var upcoming = product("PRO002", category, "Alpha", true);
        em.flush();
        assertEquals(1, products.searchStaffPage(null, "CAT001", true, null, true, false, 5, PageRequest.of(0, 10)).getTotalElements());
        category.setStatus(false);
        em.flush();
        assertEquals(0, products.searchStaffPage(null, "CAT001", null, null, true, false, 5, PageRequest.of(0, 10)).getTotalElements());
        assertEquals(2, products.searchStaffPage(null, "CAT001", false, null, false, false, 5, PageRequest.of(0, 10)).getTotalElements());
        var response = new iuh.fit.laven.dto.response.StaffProductResponse(upcoming, new iuh.fit.laven.dto.response.SalePriceRange(null, null));
        assertTrue(response.isStatus());
        assertFalse(response.isCategoryStatus());
    }

    @Autowired iuh.fit.laven.service.UserEventService userEvents;
    @Autowired UserEventRepository userEventRepository;

    @Test void userEventsPersistAndPurchaseRetriesDoNotDuplicate() {
        seedOrders(2);
        String userId = "USR2026112800000001";
        userEvents.record(userId, "PRO001", UserEvent.Type.VIEW);
        userEvents.record(userId, "PRO001", UserEvent.Type.ADD_TO_CART);
        userEvents.recordPurchase(userId, "PRO001", "ORD0000000000000000");
        userEvents.recordPurchase(userId, "PRO001", "ORD0000000000000000");
        userEvents.recordPurchase(userId, "PRO001", "ORD0000000000000001");
        em.flush();
        assertEquals(4, userEventRepository.count());
        var row = userEvents.featured(null).getFirst();
        assertEquals(1, row.viewCount());
        assertEquals(1, row.addToCartCount());
        assertEquals(6, row.purchaseCount());
        assertEquals(33, row.score());
        assertEquals(6, row.soldCount());
    }

    @Test void purchasesCountAllSizesAndColorsWithoutMultiplyingOtherEvents() {
        seedOrders(1);
        String userId = "USR2026112800000001";
        String orderId = "ORD0000000000000000";
        // Existing line: three red, size S. Add two black, size L of the same product.
        jdbc.update("INSERT INTO order_details(orderId,variantId,colorId,quantity,unitPrice,subtotal) VALUES (?,?,?,?,?,?)",
            orderId, "VAR002", "#000000", 2, 300000, 600000);
        var other = product("PRO002", category, "Beta", true);
        stock(variant("VAR003", other, "S", 100000), "#FF0000");
        em.flush();
        jdbc.update("INSERT INTO order_details(orderId,variantId,colorId,quantity,unitPrice,subtotal) VALUES (?,?,?,?,?,?)",
            orderId, "VAR003", "#FF0000", 4, 100000, 400000);
        userEvents.record(userId, "PRO001", UserEvent.Type.VIEW);
        userEvents.record(userId, "PRO001", UserEvent.Type.ADD_TO_CART);
        userEvents.recordPurchase(userId, "PRO001", orderId);
        userEvents.recordPurchase(userId, "PRO001", orderId);
        userEvents.recordPurchase(userId, "PRO002", orderId);
        var rows = userEvents.featured(null);
        assertEquals("PRO001", rows.getFirst().productId());
        var first = rows.getFirst();
        assertEquals(5, first.purchaseCount());
        assertEquals(28, first.score());
        assertEquals(1, first.viewCount());
        assertEquals(1, first.addToCartCount());
        assertEquals(5, first.soldCount());
        var second = rows.get(1);
        assertEquals("PRO002", second.productId());
        assertEquals(4, second.purchaseCount());
        assertEquals(20, second.score());
        assertEquals(0, second.viewCount());
        assertEquals(0, second.addToCartCount());
        assertEquals(4, second.soldCount());
        assertEquals(4, userEventRepository.count());
    }

    @Test void purchaseQuantitiesUseEventTimeAndIncludeWindowBoundaries() {
        seedOrders(2);
        var end = java.time.LocalDateTime.of(2026, 12, 2, 12, 0);
        var start = end.minusDays(7);
        userEventRepository.insertPurchaseIfAbsent("USR2026112800000001", "PRO001", "ORD0000000000000000", start);
        userEventRepository.insertPurchaseIfAbsent("USR2026112800000001", "PRO001", "ORD0000000000000001", end);
        var row = userEventRepository.findFeatured(start, end, null).getFirst();
        assertEquals(6, row.getPurchaseCount());
        assertEquals(30, row.getScore());
        // Move one event outside the window. Its completed order still contributes to soldCount.
        jdbc.update("UPDATE user_events SET createdAt = ? WHERE purchaseOrderId = ?",
            start.minusSeconds(1), "ORD0000000000000000");
        row = userEventRepository.findFeatured(start, end, null).getFirst();
        assertEquals(3, row.getPurchaseCount());
        assertEquals(15, row.getScore());
        assertEquals(6, row.getSoldCount());
    }
    @Test void featuredKeepsSevenDayWindowAndCategoryFilter() {
        seedOrders(1);
        var now = java.time.LocalDateTime.now();
        userEventRepository.save(new UserEvent(em.getReference(User.class, "USR2026112800000001"),
            product, UserEvent.Type.VIEW, now.minusDays(8)));
        userEventRepository.save(new UserEvent(em.getReference(User.class, "USR2026112800000001"),
            product, UserEvent.Type.ADD_TO_CART, now.minusHours(1)));
        em.flush();
        var row = userEvents.featured("CAT001").getFirst();
        assertEquals(0, row.viewCount());
        assertEquals(1, row.addToCartCount());
        assertEquals(2, row.score());
        assertEquals(3, row.soldCount());
        assertEquals("L", row.size());
        assertTrue(userEvents.featured("missing").isEmpty());
    }

    @Test void featuredExcludesUnavailableProductsAndLimitsToFive() {
        for (int i = 2; i <= 7; i++) {
            var p = product("PRO00" + i, category, "Alpha", true);
            stock(variant("VAR00" + (i + 1), p, "S", 100_000), "#FF0000");
        }
        product("PRO008", category, "Alpha", true); // No stock.
        var inactive = product("PRO009", category, "Alpha", false);
        stock(variant("VAR009", inactive, "S", 100_000), "#FF0000");
        em.flush();
        var rows = userEvents.featured(null);
        assertEquals(5, rows.size());
        assertEquals(List.of("PRO001", "PRO002", "PRO003", "PRO004", "PRO005"),
            rows.stream().map(iuh.fit.laven.service.UserEventService.RankedProduct::productId).toList());
        assertTrue(rows.stream().allMatch(row -> row.score() == 0));
        category.setStatus(false);
        em.flush();
        assertTrue(userEvents.featured(null).isEmpty());
    }

    @Test void userEventWritesParticipateInCallerRollback() {
        seedOrders(1);
        userEvents.record("USR2026112800000001", "PRO001", UserEvent.Type.VIEW);
        userEvents.recordPurchase("USR2026112800000001", "PRO001", "ORD0000000000000000");
        assertEquals(2, userEventRepository.count());
        org.springframework.test.context.transaction.TestTransaction.flagForRollback();
        org.springframework.test.context.transaction.TestTransaction.end();
        org.springframework.test.context.transaction.TestTransaction.start();
        assertEquals(0, userEventRepository.count());
    }
    private CatalogFilter filter(List<String> sizes, List<String> colors, Integer min, Integer max,
                                 Boolean onSale, String sort, int page, int pageSize) {
        return new CatalogFilter(null, null, null, null, sizes, colors, null, null, null, null,
            min, max, onSale, null, sort, page, pageSize, null);
    }
    private Product product(String id, Category c, String brand, boolean active) {
        var p = new Product(); p.setProductId(id); p.setProductName("Tên " + id); p.setCategory(c);
        p.setBrand(brand); p.setOrigin("Việt Nam"); p.setMaterial("Nhựa"); p.setStatus(active); em.persist(p); return p;
    }
    private Variant variant(String id, Product p, String size, int price) {
        var v = new Variant(); v.setVariantId(id); v.setProduct(p); v.setSize(size); v.setOriginalPrice(price); em.persist(v); return v;
    }
    private void stock(Variant v, String colorId) {
        Color color = em.find(Color.class, colorId);
        if (color == null) { color = new Color(); color.setColorId(colorId); color.setName("Màu " + colorId); em.persist(color); }
        var s = new ColorStock(); s.setId(new ColorStockId(v.getVariantId(), colorId)); s.setVariant(v); s.setColor(color); s.setStock(10); em.persist(s);
    }
}
