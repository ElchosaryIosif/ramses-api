package gr.ramsesbazaar.core.controller;

import gr.ramsesbazaar.core.dto.ReviewDtos;
import gr.ramsesbazaar.core.security.RequireAdmin;
import gr.ramsesbazaar.core.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/reviews")
@RequiredArgsConstructor
@Tag(name = "Reviews", description = "Product reviews from verified buyers, by emailed invite only")
public class ReviewController {

    private final ReviewService reviewService;

    @Operation(summary = "Open a review invite", description = "The products of the invite's order, and which are reviewed already.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The invite"),
            @ApiResponse(responseCode = "404", description = "No such link"),
            @ApiResponse(responseCode = "410", description = "The link has expired")
    })
    @GetMapping("/invite/{token}")
    public ResponseEntity<ReviewDtos.Invite> invite(@PathVariable String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviewService.invite(token));
    }

    @Operation(summary = "Review a product from an invite", description = "One review per product in the order. It waits for the shop to publish it.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Received"),
            @ApiResponse(responseCode = "404", description = "No such link"),
            @ApiResponse(responseCode = "409", description = "This product is reviewed already"),
            @ApiResponse(responseCode = "410", description = "The link has expired"),
            @ApiResponse(responseCode = "422", description = "Invalid rating, a link in the text, or a product not in the order")
    })
    @PostMapping("/invite/{token}")
    @ResponseStatus(HttpStatus.CREATED)
    public void submit(@PathVariable String token, @RequestBody ReviewDtos.Submit request) {
        // A bot filled in the hidden field: look successful, store nothing.
        if (request.website() != null && !request.website().isEmpty()) return;
        reviewService.submit(token, request);
    }

    @Operation(summary = "A product's published reviews", description = "Newest first, at most 50, with the count and average of all of them.")
    @GetMapping("/product/{productId}")
    public ResponseEntity<ReviewDtos.ProductReviews> product(@PathVariable String productId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(reviewService.published(productId));
    }

    @Operation(summary = "All reviews", description = "Newest first, at most 300, in every status.")
    @RequireAdmin
    @GetMapping
    public List<ReviewDtos.AdminReview> all() {
        return reviewService.all();
    }

    @Operation(summary = "Publish, reject or reply to a review", description = "Status PENDING, PUBLISHED or REJECTED.")
    @RequireAdmin
    @PatchMapping("/{id}")
    public ReviewDtos.AdminReview moderate(@PathVariable UUID id, @RequestBody ReviewDtos.Moderate request) {
        return reviewService.moderate(id, request);
    }
}
