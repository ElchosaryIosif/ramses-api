package gr.ramsesbazaar.core.controller;

import com.jayway.jsonpath.JsonPath;
import gr.ramsesbazaar.core.repository.ShopOrderRepository;
import gr.ramsesbazaar.core.service.OrderPlaced;
import gr.ramsesbazaar.core.service.ReviewService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class ApiTests {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private PlacedOrders placed;

    @Autowired
    private ReviewService reviewService;

    @Autowired
    private ShopOrderRepository orderRepository;

    private MockMvc mvc;

    /** Collects the after-commit order events, the same ones the order email is sent from. */
    @TestConfiguration
    static class PlacedOrdersConfig {
        @Bean
        PlacedOrders placedOrders() {
            return new PlacedOrders();
        }
    }

    static class PlacedOrders {
        final List<OrderPlaced> events = new CopyOnWriteArrayList<>();

        @TransactionalEventListener
        void on(OrderPlaced event) {
            events.add(event);
        }
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private String login(String password) throws Exception {
        String body = mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + password + "\",\"remember\":true}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private static String product(String id, String price, boolean stock, String image) {
        return "{\"id\":\"" + id + "\",\"name\":\"Item " + id + "\",\"cat\":\"jewelry\",\"price\":" + price
                + ",\"tag\":\"new\",\"desc\":\"d\",\"stock\":" + stock
                + (image == null ? "" : ",\"image\":\"" + image + "\"") + ",\"createdAt\":1700000000000}";
    }

    private void saveCatalogue(String token, int baseRev, String... products) throws Exception {
        mvc.perform(put("/api/products").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseRev\":" + baseRev + ",\"products\":[" + String.join(",", products) + "]}"))
                .andExpect(status().isOk());
    }

    @Test
    void emptyCatalogueIsPublic() throws Exception {
        mvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rev").value(0))
                .andExpect(jsonPath("$.products", hasSize(0)));
    }

    @Test
    void seededSettingsArePublic() throws Exception {
        mvc.perform(get("/api/settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void wrongPasswordIsRejected() throws Exception {
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"nope\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("wrong_password"));
    }

    @Test
    void defaultPasswordSignsInAndIsFlagged() throws Exception {
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"ramses1996\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status.defaultPassword").value(true))
                .andExpect(jsonPath("$.status.secure").value(true));
    }

    @Test
    void adminEndpointsNeedAToken() throws Exception {
        mvc.perform(put("/api/products").contentType(MediaType.APPLICATION_JSON).content("{\"baseRev\":0,\"products\":[]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/session").header(HttpHeaders.AUTHORIZATION, "Bearer forged.token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void savesCatalogueStoresImagesAndRejectsStaleRevisions() throws Exception {
        String token = login("ramses1996");
        String dataUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(PNG);
        saveCatalogue(token, 0, product("abcd1", "12.5", true, dataUrl));

        String body = mvc.perform(get("/api/products"))
                .andExpect(jsonPath("$.rev").value(1))
                .andExpect(jsonPath("$.products[0].price").value(12.5))
                .andExpect(jsonPath("$.products[0].image", startsWith("/api/images/")))
                .andReturn().getResponse().getContentAsString();
        String image = JsonPath.read(body, "$.products[0].image");

        mvc.perform(get(image))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/png"))
                .andExpect(content().bytes(PNG));

        mvc.perform(put("/api/products").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseRev\":0,\"products\":[]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.rev").value(1))
                .andExpect(jsonPath("$.products", hasSize(1)));

        // Removing the product drops its now-unreferenced photo.
        saveCatalogue(token, 1);
        mvc.perform(get(image)).andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidProducts() throws Exception {
        String token = login("ramses1996");
        mvc.perform(put("/api/products").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseRev\":0,\"products\":[" + product("x", "1", true, null) + "]}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("invalid_product"));
        mvc.perform(put("/api/products").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseRev\":0,\"products\":[" + product("dupe1", "1", true, null) + ","
                                + product("dupe1", "2", true, null) + "]}"))
                .andExpect(jsonPath("$.error").value("duplicate_id"));
    }

    @Test
    void ordersArePricedFromTheCatalogue() throws Exception {
        String token = login("ramses1996");
        saveCatalogue(token, 0, product("ring1", "20", true, null), product("gone1", "5", false, null));

        String order = "{\"name\":\"Μαρία\",\"phone\":\"690\",\"email\":\"m@x.gr\",\"address\":\"Καλαμάτα\","
                + "\"items\":[{\"id\":\"ring1\",\"qty\":2}]}";
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(order))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtotal").value(40))
                .andExpect(jsonPath("$.shipping").value(3.5))
                .andExpect(jsonPath("$.total").value(43.5));

        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(order.replace("ring1\",\"qty\":2", "gone1\",\"qty\":1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("unavailable_product"));

        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(order.replace("\"name\":\"Μαρία\"", "\"name\":\"\"")))
                .andExpect(status().isUnprocessableContent());

        // Only the accepted order is announced, with catalogue prices.
        assertThat(placed.events).singleElement().satisfies(o -> {
            assertThat(o.name()).isEqualTo("Μαρία");
            assertThat(o.items()).singleElement().satisfies(l -> assertThat(l.qty()).isEqualTo(2));
            assertThat(o.total()).isEqualByComparingTo("43.50");
        });

        String list = mvc.perform(get("/api/orders").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].items[0].name").value("Item ring1"))
                .andExpect(jsonPath("$[0].status").value("NEW"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(list, "$[0].id");

        mvc.perform(patch("/api/orders/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"SHIPPED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SHIPPED"));
    }

    @Test
    void honeypotOrdersAreNotStored() throws Exception {
        String token = login("ramses1996");
        saveCatalogue(token, 0, product("ring1", "20", true, null));
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"b\",\"phone\":\"1\",\"email\":\"b@b\",\"address\":\"a\","
                                + "\"items\":[{\"id\":\"ring1\",\"qty\":1}],\"website\":\"spam\"}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/orders").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$", hasSize(0)));
        assertThat(placed.events).isEmpty();
    }

    @Test
    void changingThePasswordSignsOutOldSessions() throws Exception {
        String old = login("ramses1996");
        mvc.perform(post("/api/password").header(HttpHeaders.AUTHORIZATION, "Bearer " + old)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"current\":\"ramses1996\",\"next\":\"short\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("weak_password"));

        String body = mvc.perform(post("/api/password").header(HttpHeaders.AUTHORIZATION, "Bearer " + old)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"current\":\"ramses1996\",\"next\":\"kalamata-2026\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status.defaultPassword").value(false))
                .andReturn().getResponse().getContentAsString();
        String fresh = JsonPath.read(body, "$.token");

        mvc.perform(get("/api/session").header(HttpHeaders.AUTHORIZATION, "Bearer " + old))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/session").header(HttpHeaders.AUTHORIZATION, "Bearer " + fresh))
                .andExpect(status().isOk());
        login("kalamata-2026");
    }

    @Test
    void settingsUpdateOnlyTheGivenFields() throws Exception {
        String token = login("ramses1996");
        mvc.perform(put("/api/settings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"settings\":{\"iban\":\" GR16 0110 \"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.iban").value("GR16 0110"))
                .andExpect(jsonPath("$.bank").doesNotExist());
    }

    @Test
    void corsAllowsTheShopAndNobodyElse() throws Exception {
        mvc.perform(options("/api/products").header(HttpHeaders.ORIGIN, "https://ramsesbazaar.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://ramsesbazaar.com"));
        mvc.perform(options("/api/products").header(HttpHeaders.ORIGIN, "https://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT"))
                .andExpect(status().isForbidden());
    }

    @Test
    void productPagesAreListedAndDescribedForSearchEngines() throws Exception {
        String token = login("ramses1996");
        String dataUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(PNG);
        String greek = "{\"id\":\"k3x9a\",\"name\":\"Ασημένιο βραχιόλι <b>\",\"cat\":\"jewelry\",\"price\":24.5,"
                + "\"tag\":\"\",\"desc\":\"\",\"stock\":false,\"image\":\"" + dataUrl + "\",\"createdAt\":1}";
        String emoji = "{\"id\":\"wal01\",\"name\":\"Indian Elephant 🐘 🇮🇳\",\"cat\":\"clothes\",\"price\":15,"
                + "\"tag\":\"\",\"desc\":\"Boho wallet, handmade. #RamsesBazaar #Boho\",\"stock\":true,\"image\":\""
                + dataUrl + "\",\"createdAt\":2}";
        saveCatalogue(token, 0, greek, product("abcd1", "60", true, null), emoji);

        mvc.perform(get("/api/products"))
                .andExpect(jsonPath("$.products[0].slug").value("asimenio-vrachioli-b-k3x9a"))
                .andExpect(jsonPath("$.products[1].slug").value("item-abcd1-abcd1"));

        String sitemap = mvc.perform(get("/api/seo/sitemap.xml"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith("application/xml")))
                .andReturn().getResponse().getContentAsString();
        assertThat(sitemap)
                .contains("<loc>https://ramsesbazaar.com/</loc>")
                .contains("<loc>https://ramsesbazaar.com/p/asimenio-vrachioli-b-k3x9a</loc>")
                .contains("<image:loc>http://localhost/api/images/")
                .contains("<loc>https://ramsesbazaar.com/p/item-abcd1-abcd1</loc>");

        String head = mvc.perform(get("/api/seo/product/asimenio-vrachioli-b-k3x9a"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith("text/html")))
                .andReturn().getResponse().getContentAsString();
        assertThat(head)
                .contains("<title>Ασημένιο βραχιόλι &lt;b&gt; | Ramses Bazaar</title>")
                .contains("<link rel=\"canonical\" href=\"https://ramsesbazaar.com/p/asimenio-vrachioli-b-k3x9a\" />")
                .contains("<meta property=\"og:image\" content=\"http://localhost/api/images/")
                .contains("<link rel=\"preload\" as=\"image\" href=\"http://localhost/api/images/")
                .contains("\"price\":\"24.50\"")
                .contains("\"availability\":\"https://schema.org/OutOfStock\"")
                .contains("\"value\":\"3.50\"")
                .contains("Ασημένιο βραχιόλι \\u003cb\\u003e")
                .contains("<script type=\"application/json\" id=\"product-data\">{\"id\":\"k3x9a\",")
                .contains("\"price\":24.50,")
                .contains("\"stock\":false,\"image\":\"/api/images/")
                .contains("\"slug\":\"asimenio-vrachioli-b-k3x9a\"}</script>")
                .doesNotContain("<b>");

        String feed = mvc.perform(get("/api/seo/merchant-feed.xml"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith("application/xml")))
                .andReturn().getResponse().getContentAsString();
        assertThat(feed)
                .contains("<rss version=\"2.0\" xmlns:g=\"http://base.google.com/ns/1.0\">")
                .contains("<g:id>k3x9a</g:id>")
                .contains("<g:title>Ασημένιο βραχιόλι &lt;b&gt;</g:title>")
                .contains("<g:link>https://ramsesbazaar.com/p/asimenio-vrachioli-b-k3x9a</g:link>")
                .contains("<g:image_link>http://localhost/api/images/")
                .contains("<g:availability>out_of_stock</g:availability>")
                .contains("<g:price>24.50 EUR</g:price>")
                .contains("<g:identifier_exists>no</g:identifier_exists>")
                .doesNotContain("<g:brand>")
                // No description written: a plain sentence, without the price.
                .contains("<g:description>Ασημένιο βραχιόλι &lt;b&gt; – Κοσμήματα από το Ramses Bazaar, gift shop στην Καλαμάτα από το 1996.</g:description>")
                // Emoji out of titles, hashtags out of descriptions, broad category for "clothes".
                .contains("<g:title>Indian Elephant</g:title>")
                .contains("<g:description>Boho wallet, handmade.</g:description>")
                .contains("<g:google_product_category>Apparel &amp; Accessories</g:google_product_category>")
                .contains("<g:google_product_category>Apparel &amp; Accessories &gt; Jewelry</g:google_product_category>")
                // The product without a photo is left out.
                .doesNotContain("<g:id>abcd1</g:id>");
        assertThat(sitemap).contains("<loc>https://ramsesbazaar.com/policies</loc>");

        // An old address (the product was renamed) still finds the product, and points at the new one.
        assertThat(mvc.perform(get("/api/seo/product/old-name-k3x9a")).andReturn().getResponse().getContentAsString())
                .contains("href=\"https://ramsesbazaar.com/p/asimenio-vrachioli-b-k3x9a\"");

        // Free shipping from €50.
        assertThat(mvc.perform(get("/api/seo/product/item-abcd1-abcd1")).andReturn().getResponse().getContentAsString())
                .contains("\"value\":\"0\"")
                .contains("InStock");

        String body = mvc.perform(get("/api/seo/product-body/asimenio-vrachioli-b-k3x9a"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(body)
                .startsWith("<main id=\"main\"><section class=\"product-page\">")
                .contains("<h1 class=\"product-detail-name\">Ασημένιο βραχιόλι &lt;b&gt;</h1>")
                .contains("<img src=\"http://localhost/api/images/")
                .contains("<p class=\"product-detail-price\">€24.50</p>")
                .contains("<p class=\"product-stock out\">Εκτός αποθέματος</p>")
                .contains("disabled=\"\">Εξαντλήθηκε</button>")
                .doesNotContain("product-detail-desc");
        mvc.perform(get("/api/seo/product-body/nothing-here")).andExpect(status().isNotFound());

        assertThat(mvc.perform(get("/api/seo/product/nothing-here")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString())
                .contains("<meta name=\"robots\" content=\"noindex\" />");
    }

    @Test
    void onlyInvitedBuyersCanReviewAndOnlyPublishedReviewsShow() throws Exception {
        String admin = login("ramses1996");
        saveCatalogue(admin, 0, product("ring1", "20", true, null), product("other", "9", true, null));
        String order = "{\"name\":\"Μαρία Κωνσταντίνου\",\"phone\":\"690\",\"email\":\"m@x.gr\","
                + "\"address\":\"Καλαμάτα\",\"items\":[{\"id\":\"ring1\",\"qty\":2}]}";
        String receipt = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(order))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID orderId = UUID.fromString(JsonPath.read(receipt, "$.id"));

        // Not shipped yet: no invite is due.
        Instant now = Instant.now();
        assertThat(reviewService.ordersDueForInvite(now)).isEmpty();

        mvc.perform(patch("/api/orders/" + orderId).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"SHIPPED\"}")).andExpect(status().isOk());
        assertThat(orderRepository.findById(orderId).orElseThrow().getShippedAt()).isNotNull();
        // Shipped just now: still too early.
        assertThat(reviewService.ordersDueForInvite(now)).isEmpty();
        Instant later = now.plus(ReviewService.INVITE_AFTER_SHIPPING).plus(Duration.ofHours(1));
        assertThat(reviewService.ordersDueForInvite(later)).containsExactly(orderId);

        String token = reviewService.prepareInvite(orderId, now).orElseThrow().token();
        reviewService.markInviteSent(orderId, now);
        assertThat(reviewService.ordersDueForInvite(later)).isEmpty();

        // Unknown links get nothing.
        mvc.perform(get("/api/reviews/invite/" + "A".repeat(43))).andExpect(status().isNotFound());
        mvc.perform(get("/api/reviews/invite/short")).andExpect(status().isNotFound());

        mvc.perform(get("/api/reviews/invite/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Μαρία"))
                .andExpect(jsonPath("$.suggestedAuthor").value("Μαρία Κ."))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].productId").value("ring1"))
                .andExpect(jsonPath("$.items[0].reviewed").value(false));

        String review = "{\"productId\":\"ring1\",\"rating\":5,\"body\":\"Πανέμορφο!\",\"author\":\"\"}";
        // Only products from this order, real ratings and no links.
        mvc.perform(post("/api/reviews/invite/" + token).contentType(MediaType.APPLICATION_JSON)
                        .content(review.replace("ring1", "other")))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.error").value("not_in_order"));
        mvc.perform(post("/api/reviews/invite/" + token).contentType(MediaType.APPLICATION_JSON)
                        .content(review.replace("\"rating\":5", "\"rating\":6")))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post("/api/reviews/invite/" + token).contentType(MediaType.APPLICATION_JSON)
                        .content(review.replace("Πανέμορφο!", "cheap pills at www.spam.example")))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.error").value("links_not_allowed"));

        mvc.perform(post("/api/reviews/invite/" + token).contentType(MediaType.APPLICATION_JSON).content(review))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/reviews/invite/" + token).contentType(MediaType.APPLICATION_JSON).content(review))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("already_reviewed"));
        mvc.perform(get("/api/reviews/invite/" + token)).andExpect(jsonPath("$.items[0].reviewed").value(true));

        // Waits for the shop: nothing public yet.
        mvc.perform(get("/api/reviews/product/ring1"))
                .andExpect(jsonPath("$.count").value(0)).andExpect(jsonPath("$.reviews", hasSize(0)));
        assertThat(mvc.perform(get("/api/seo/product/item-ring1-ring1")).andReturn().getResponse().getContentAsString())
                .doesNotContain("aggregateRating");

        mvc.perform(get("/api/reviews")).andExpect(status().isUnauthorized());
        String list = mvc.perform(get("/api/reviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].author").value("Μαρία Κ."))
                .andExpect(jsonPath("$[0].customerName").value("Μαρία Κωνσταντίνου"))
                .andReturn().getResponse().getContentAsString();
        String reviewId = JsonPath.read(list, "$[0].id");

        mvc.perform(patch("/api/reviews/" + reviewId).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PUBLISHED\",\"reply\":\"Ευχαριστούμε!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.publishedAt").isNotEmpty());

        mvc.perform(get("/api/reviews/product/ring1"))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.average").value(5.0))
                .andExpect(jsonPath("$.reviews[0].author").value("Μαρία Κ."))
                .andExpect(jsonPath("$.reviews[0].reply").value("Ευχαριστούμε!"))
                // Never the customer's email or full name.
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("m@x.gr"))));
        assertThat(mvc.perform(get("/api/seo/product/item-ring1-ring1")).andReturn().getResponse().getContentAsString())
                .contains("\"aggregateRating\":{\"@type\":\"AggregateRating\",\"ratingValue\":\"5.0\"")
                .contains("\"reviewCount\":1")
                .contains("\"author\":{\"@type\":\"Person\",\"name\":\"Μαρία Κ.\"}")
                .contains("\"reviewBody\":\"Πανέμορφο!\"");

        // A cancelled order is no longer a verified purchase.
        mvc.perform(patch("/api/orders/" + orderId).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/reviews/invite/" + token)).andExpect(status().isNotFound());
    }
}
