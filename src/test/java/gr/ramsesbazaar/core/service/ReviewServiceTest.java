package gr.ramsesbazaar.core.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewServiceTest {

    @Test
    void showsFirstNameAndInitialOnly() {
        assertThat(ReviewService.displayName("Μαρία Κωνσταντίνου")).isEqualTo("Μαρία Κ.");
        assertThat(ReviewService.displayName("  sarah   jane miller ")).isEqualTo("sarah M.");
        assertThat(ReviewService.displayName("Νίκος")).isEqualTo("Νίκος");
        assertThat(ReviewService.firstName("Μαρία Κωνσταντίνου")).isEqualTo("Μαρία");
    }

    @Test
    void hashIsStableHex() {
        assertThat(ReviewService.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void inviteEmailIsBilingualWithTheLink() {
        String body = ReviewInviteJob.body("Μαρία", List.of("Ασημένιο δαχτυλίδι"), "https://ramsesbazaar.com/review/t0k");
        assertThat(body)
                .startsWith("Γεια σας Μαρία,")
                .contains("• Ασημένιο δαχτυλίδι")
                .contains("Hello Μαρία,")
                .contains("60 ημέρες", "60 days");
        assertThat(body.split("https://ramsesbazaar.com/review/t0k", -1)).hasSize(3);
    }
}
