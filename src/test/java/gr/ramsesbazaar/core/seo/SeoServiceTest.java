package gr.ramsesbazaar.core.seo;

import gr.ramsesbazaar.core.config.AppProperties;
import gr.ramsesbazaar.core.entity.Product;
import gr.ramsesbazaar.core.entity.Review;
import gr.ramsesbazaar.core.repository.ProductRepository;
import gr.ramsesbazaar.core.repository.RatingSummary;
import gr.ramsesbazaar.core.repository.ReviewRepository;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SeoServiceTest {

    private final ReviewRepository reviews = mock(ReviewRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final SeoService seo = new SeoService(products, reviews,
            new AppProperties("s", "p", null, null, "https://ramsesbazaar.com"));

    private JsonNode productJsonLd(String category, String price) {
        Product p = new Product();
        p.setId("k3x9a");
        p.setName("Scarab necklace");
        p.setCategory(category);
        p.setPrice(new BigDecimal(price));
        p.setImage("/api/images/k3x9a.jpg");
        Matcher m = Pattern.compile("<script type=\"application/ld\\+json\">(.*?)</script>")
                .matcher(seo.productHead(p, "https://api.ramsesbazaar.com"));
        assertThat(m.find()).isTrue();
        return JsonMapper.builder().build().readTree(m.group(1));
    }

    @Test
    void categoryIsGoogleTaxonomy() {
        assertThat(productJsonLd("jewelry", "20").path("category").asString())
                .isEqualTo("Apparel & Accessories > Jewelry");
        assertThat(productJsonLd("unknown", "20").has("category")).isFalse();
    }

    @Test
    void offerHasDeliveryTimeAndReturnPolicy() {
        JsonNode offer = productJsonLd("jewelry", "20").path("offers");
        JsonNode delivery = offer.path("shippingDetails").path("deliveryTime");
        assertThat(delivery.path("handlingTime").path("unitCode").asString()).isEqualTo("DAY");
        assertThat(delivery.path("transitTime").path("maxValue").asInt()).isEqualTo(3);
        assertThat(offer.path("shippingDetails").path("shippingRate").path("value").asString()).isEqualTo("3.50");

        JsonNode returns = offer.path("hasMerchantReturnPolicy");
        assertThat(returns.path("@type").asString()).isEqualTo("MerchantReturnPolicy");
        assertThat(returns.path("applicableCountry").asString()).isEqualTo("GR");
        assertThat(returns.path("merchantReturnDays").asInt()).isEqualTo(14);
        assertThat(returns.path("returnFees").asString()).endsWith("ReturnFeesCustomerResponsibility");
    }

    @Test
    void noRatingWithoutReviews() {
        JsonNode ld = productJsonLd("jewelry", "20");
        assertThat(ld.has("aggregateRating")).isFalse();
        assertThat(ld.has("review")).isFalse();
    }

    @Test
    void publishedReviewsGiveARating() {
        when(reviews.summary("k3x9a")).thenReturn(new RatingSummary(3L, 4.666));
        Review r = new Review();
        r.setAuthor("Μαρία Κ.");
        r.setRating(4);
        r.setBody("Ωραίο");
        r.setCreatedAt(Instant.parse("2026-12-01T22:30:00Z"));
        when(reviews.findByProductIdAndStatusOrderByCreatedAtDesc(eq("k3x9a"), any(), any())).thenReturn(List.of(r));

        JsonNode ld = productJsonLd("jewelry", "20");
        assertThat(ld.path("aggregateRating").path("ratingValue").asString()).isEqualTo("4.7");
        assertThat(ld.path("aggregateRating").path("reviewCount").asInt()).isEqualTo(3);
        JsonNode review = ld.path("review").get(0);
        assertThat(review.path("author").path("name").asString()).isEqualTo("Μαρία Κ.");
        assertThat(review.path("reviewRating").path("ratingValue").asString()).isEqualTo("4");
        // Athens time: 00:30 on 2 December.
        assertThat(review.path("datePublished").asString()).isEqualTo("2026-12-02");
    }

    @Test
    void productLinksPointToEveryProductPage() {
        Product a = new Product();
        a.setId("k3x9a");
        a.setName("Scarab <necklace>");
        a.setCategory("jewelry");
        a.setPrice(new BigDecimal("12.50"));
        when(products.findAllByOrderByPositionAsc()).thenReturn(List.of(a));
        assertThat(seo.productLinks())
                .contains("<a href=\"/p/" + Slugs.of(a) + "\">Scarab &lt;necklace&gt;</a>")
                .contains("€12.50")
                .contains("<a href=\"/policies\">");
    }

    @Test
    void noProductLinksWithoutProducts() {
        when(products.findAllByOrderByPositionAsc()).thenReturn(List.of());
        assertThat(seo.productLinks()).isEmpty();
    }
}
