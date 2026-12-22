package kz.maksflower.catalog;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import kz.maksflower.testing.Tokens;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class CatalogApiTest extends CatalogTestBase {
    @MockitoSpyBean
    StringRedisTemplate redis;

    @Test
    void listsAndFiltersPublicCatalog() throws Exception {
        mvc.perform(get("/api/bouquets?category=PEONIES"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].priceKzt").isNumber());
        mvc.perform(get("/api/bouquets/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not-found"));
        mvc.perform(get("/api/bouquets?category=CACTI")).andExpect(status().isBadRequest());
    }

    @Test
    void cachesReadsAndFloristEditIsVisibleImmediately() throws Exception {
        assertThat(availableInCatalog()).isZero();
        supply(5); // в обход сервиса: кэш об этом не знает
        assertThat(availableInCatalog()).isZero();

        asFlorist(post("/api/admin/bouquets/{id}/restock", bouquet), "{\"quantity\":3}", 200);

        assertThat(availableInCatalog()).isEqualTo(8);
    }

    @Test
    void tellsWhereAnswerCameFrom() throws Exception {
        String uri = "/api/bouquets/" + bouquet;
        // Соседний тест «роняет» Redis, и кэш ещё несколько секунд его не трогает
        await().atMost(10, SECONDS).until(() -> !"BYPASS"
                .equals(mvc.perform(get("/api/bouquets"))
                        .andReturn()
                        .getResponse()
                        .getHeader("X-Cache")));
        mvc.perform(get(uri)).andExpect(header().string("X-Cache", "MISS"));
        mvc.perform(get(uri)).andExpect(header().string("X-Cache", "HIT"));
        mvc.perform(get("/api/bouquets?category=TULIPS"))
                .andExpect(
                        jsonPath("$[?(@.slug == 'spring-tulips')].occasions[0]").value("MARCH_8"));
    }

    @Test
    void raceUsesHiddenCopyWithSingleItem() throws Exception {
        String token = "Bearer " + Tokens.customer(UUID.randomUUID());
        String started = mvc.perform(post("/api/lab/race")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bouquetId\":\"" + bouquet + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.available").value(1))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String copy = com.jayway.jsonpath.JsonPath.read(started, "$.bouquetId");
        mvc.perform(get("/api/lab/race/" + copy).header("Authorization", token))
                .andExpect(jsonPath("$.supplied").value(1))
                .andExpect(jsonPath("$.rejected").value(0));
        // Настоящий букет не тронут, копии нет ни в витрине, ни у флориста
        assertThat(stock()).isEqualTo(new Stock(0, 0, 0, 0));
        mvc.perform(get("/api/bouquets?category=MIXED"))
                .andExpect(jsonPath("$[?(@.id == '" + copy + "')]").isEmpty());
        mvc.perform(get("/api/admin/stock").header("Authorization", "Bearer " + Tokens.florist()))
                .andExpect(jsonPath("$[?(@.bouquetId == '" + copy + "')]").isEmpty());
        mvc.perform(post("/api/lab/race")).andExpect(status().isUnauthorized());
    }

    @Test
    void servesCatalogWithoutRedis() throws Exception {
        org.mockito.Mockito.doThrow(new RedisConnectionFailureException("down"))
                .when(redis)
                .opsForValue();

        mvc.perform(get("/api/bouquets/" + bouquet)).andExpect(status().isOk());
    }

    @Test
    void secondFloristWithStaleVersionGetsConflict() throws Exception {
        asFlorist(patch("/api/admin/bouquets/{id}", bouquet), "{\"priceKzt\":2000,\"version\":0}", 200);
        asFlorist(patch("/api/admin/bouquets/{id}", bouquet), "{\"priceKzt\":3000,\"version\":0}", 409);
        asFlorist(post("/api/admin/bouquets/{id}/restock", bouquet), "{\"quantity\":0}", 400);
    }

    @Test
    void customerCannotManageStock() throws Exception {
        mvc.perform(get("/api/admin/stock")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/stock").header("Authorization", "Bearer " + Tokens.customer(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    private void asFlorist(MockHttpServletRequestBuilder request, String body, int expected) throws Exception {
        mvc.perform(request.header("Authorization", "Bearer " + Tokens.florist())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().is(expected));
    }

    private int availableInCatalog() throws Exception {
        String body = mvc.perform(get("/api/bouquets/" + bouquet))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(body, "$.available");
    }
}
