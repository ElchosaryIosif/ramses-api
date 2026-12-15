package gr.ramsesbazaar.core.seo;

import gr.ramsesbazaar.core.config.AppProperties;
import gr.ramsesbazaar.core.entity.Product;
import gr.ramsesbazaar.core.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class SeoServiceTest {

    private final SeoService seo = new SeoService(mock(ProductRepository.class),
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
}
