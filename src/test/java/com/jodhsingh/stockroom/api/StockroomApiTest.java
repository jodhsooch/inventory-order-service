package com.jodhsingh.stockroom.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jodhsingh.stockroom.api.dto.OrderRequest;
import com.jodhsingh.stockroom.repository.ProductRepository;
import com.jodhsingh.stockroom.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class StockroomApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrderService orderService;

    @Autowired
    private ProductRepository productRepository;

    private long createProduct(String sku, String price, int stock) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"%s","name":"Product %s","description":"Test product",
                                 "price":%s,"stockQuantity":%d}
                                """.formatted(sku, sku, price, stock)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private String orderJson(long productId, int quantity) {
        return """
                {"customerEmail":"buyer@example.com",
                 "items":[{"productId":%d,"quantity":%d}]}
                """.formatted(productId, quantity);
    }

    private int stockOf(long productId) {
        return productRepository.findById(productId).orElseThrow().getStockQuantity();
    }

    @Test
    void placingAnOrderReservesStockAndTotalsCorrectly() throws Exception {
        long productId = createProduct("T-ORDER-1", "25.50", 10);

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(productId, 4)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(102.00))
                .andExpect(jsonPath("$.items[0].unitPrice").value(25.50))
                .andExpect(jsonPath("$.items[0].lineTotal").value(102.00));

        assertThat(stockOf(productId)).isEqualTo(6);
    }

    @Test
    void orderKeepsPriceSnapshotWhenCataloguePriceChanges() throws Exception {
        long productId = createProduct("T-SNAPSHOT-1", "10.00", 5);
        MvcResult placed = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(productId, 2)))
                .andExpect(status().isCreated())
                .andReturn();
        String orderId = objectMapper.readTree(placed.getResponse().getContentAsString())
                .get("id").asText();

        mockMvc.perform(put("/api/v1/products/" + productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Product T-SNAPSHOT-1","description":"Test product","price":99.99}
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/orders/" + orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(20.00))
                .andExpect(jsonPath("$.items[0].unitPrice").value(10.00));
    }

    @Test
    void insufficientStockRejectsWholeOrderWithoutPartialReservation() throws Exception {
        long plentyId = createProduct("T-PARTIAL-1", "5.00", 10);
        long scarceId = createProduct("T-PARTIAL-2", "5.00", 1);

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerEmail":"buyer@example.com","items":[
                                  {"productId":%d,"quantity":3},
                                  {"productId":%d,"quantity":2}]}
                                """.formatted(plentyId, scarceId)))
                .andExpect(status().isConflict());

        // The first line must not have been reserved either: all or nothing.
        assertThat(stockOf(plentyId)).isEqualTo(10);
        assertThat(stockOf(scarceId)).isEqualTo(1);
    }

    @Test
    void idempotencyKeyMakesCheckoutRetriesSafe() throws Exception {
        long productId = createProduct("T-IDEMPOTENT-1", "15.00", 10);
        String payload = orderJson(productId, 2);

        MvcResult first = mockMvc.perform(post("/api/v1/orders")
                        .header("Idempotency-Key", "checkout-abc-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andReturn();
        MvcResult replay = mockMvc.perform(post("/api/v1/orders")
                        .header("Idempotency-Key", "checkout-abc-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode firstBody = objectMapper.readTree(first.getResponse().getContentAsString());
        JsonNode replayBody = objectMapper.readTree(replay.getResponse().getContentAsString());
        assertThat(replayBody.get("id").asText()).isEqualTo(firstBody.get("id").asText());
        assertThat(stockOf(productId)).isEqualTo(8);
    }

    @Test
    void cancellingAnOrderReturnsItsStock() throws Exception {
        long productId = createProduct("T-CANCEL-1", "20.00", 5);
        MvcResult placed = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(productId, 3)))
                .andExpect(status().isCreated())
                .andReturn();
        String orderId = objectMapper.readTree(placed.getResponse().getContentAsString())
                .get("id").asText();
        assertThat(stockOf(productId)).isEqualTo(2);

        mockMvc.perform(patch("/api/v1/orders/" + orderId + "/status")
                        .param("status", "CANCELLED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(stockOf(productId)).isEqualTo(5);
    }

    @Test
    void invalidStatusTransitionsAreRejected() throws Exception {
        long productId = createProduct("T-STATE-1", "20.00", 5);
        MvcResult placed = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(productId, 1)))
                .andExpect(status().isCreated())
                .andReturn();
        String orderId = objectMapper.readTree(placed.getResponse().getContentAsString())
                .get("id").asText();

        // PENDING cannot jump straight to SHIPPED.
        mockMvc.perform(patch("/api/v1/orders/" + orderId + "/status")
                        .param("status", "SHIPPED"))
                .andExpect(status().isConflict());

        mockMvc.perform(patch("/api/v1/orders/" + orderId + "/status")
                        .param("status", "CONFIRMED"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/orders/" + orderId + "/status")
                        .param("status", "SHIPPED"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/orders/" + orderId + "/status")
                        .param("status", "DELIVERED"))
                .andExpect(status().isOk());
        // DELIVERED is terminal.
        mockMvc.perform(patch("/api/v1/orders/" + orderId + "/status")
                        .param("status", "CANCELLED"))
                .andExpect(status().isConflict());
    }

    @Test
    void concurrentOrdersCannotOversellTheLastUnit() throws Exception {
        long productId = createProduct("T-RACE-1", "50.00", 1);
        int contenders = 8;
        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        try {
            List<Future<?>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < contenders; i++) {
                String key = "race-" + UUID.randomUUID();
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        orderService.placeOrder(new OrderRequest("buyer@example.com",
                                List.of(new OrderRequest.Line(productId, 1))), key);
                        succeeded.incrementAndGet();
                    } catch (Exception ex) {
                        rejected.incrementAndGet();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(succeeded.get()).isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(contenders - 1);
        assertThat(stockOf(productId)).isEqualTo(0);
    }

    @Test
    void stockAdjustmentsCannotDriveStockBelowZero() throws Exception {
        long productId = createProduct("T-ADJUST-1", "9.99", 3);

        mockMvc.perform(post("/api/v1/products/" + productId + "/stock-adjustments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delta":7,"reason":"Restock"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity").value(10));

        mockMvc.perform(post("/api/v1/products/" + productId + "/stock-adjustments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delta":-11,"reason":"Damage"}
                                """))
                .andExpect(status().isConflict());

        assertThat(stockOf(productId)).isEqualTo(10);
    }

    @Test
    void duplicateSkuAndInvalidRequestsAreRejected() throws Exception {
        createProduct("T-DUP-1", "9.99", 3);

        mockMvc.perform(post("/api/v1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"T-DUP-1","name":"Copy","price":1.00,"stockQuantity":1}
                                """))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerEmail":"not-an-email","items":[]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.customerEmail").exists());
    }

    @Test
    void listsSeededProductsAndOrders() throws Exception {
        mockMvc.perform(get("/api/v1/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.totalElements").isNumber());

        mockMvc.perform(get("/api/v1/products").param("q", "keyboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sku").value("KB-100"));

        mockMvc.perform(get("/api/v1/orders").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }
}
