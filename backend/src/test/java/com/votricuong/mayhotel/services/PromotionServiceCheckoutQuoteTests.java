package com.votricuong.mayhotel.services;

import com.votricuong.mayhotel.documents.Promotion;
import com.votricuong.mayhotel.repositories.CustomerPromotionRepository;
import com.votricuong.mayhotel.repositories.CustomerRepository;
import com.votricuong.mayhotel.repositories.InvoiceRepository;
import com.votricuong.mayhotel.repositories.PromotionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PromotionServiceCheckoutQuoteTests {
    private PromotionRepository promotionRepository;
    private CustomerPromotionRepository customerPromotionRepository;
    private PromotionService promotionService;

    @BeforeEach
    void setUp() {
        promotionRepository = mock(PromotionRepository.class);
        customerPromotionRepository = mock(CustomerPromotionRepository.class);
        promotionService = new PromotionService(
                promotionRepository,
                mock(MongoTemplate.class),
                mock(SequenceGeneratorService.class),
                mock(InvoiceRepository.class),
                customerPromotionRepository,
                mock(CustomerRepository.class),
                mock(NotificationService.class));

        when(promotionRepository.findAll()).thenReturn(List.of(
                promotion(1L, "Ưu đãi tự động", 20D, "PUBLIC", "SPECIAL_DATE", null),
                promotion(2L, "Voucher riêng tư", 10D, "PRIVATE", "VOUCHER", "PRIVATE10")));
        when(customerPromotionRepository.existsByPromotionIdAndCustomerIdAndStatus(2L, 99L, "UNUSED"))
                .thenReturn(true);
        when(customerPromotionRepository.findByCustomerId(99L)).thenReturn(List.of());
    }

    @Test
    void selectsOnlyTheHigherDiscountWhenVoucherIsEntered() {
        PromotionService.CheckoutQuote quote = promotionService.quoteForCheckout(
                1_000_000, 1, 2, 1, new java.util.Date(), new java.util.Date(),
                1L, "PRIVATE10", 99L);

        assertTrue(quote.voucherValid());
        assertEquals(1L, quote.selected().promotion().getId());
        assertEquals(200_000D, quote.selected().discount());
    }

    @Test
    void selectsPrivateVoucherWhenItGivesTheHigherDiscount() {
        when(promotionRepository.findAll()).thenReturn(List.of(
                promotion(1L, "Ưu đãi tự động", 5D, "PUBLIC", "SPECIAL_DATE", null),
                promotion(2L, "Voucher riêng tư", 10D, "PRIVATE", "VOUCHER", "PRIVATE10")));

        PromotionService.CheckoutQuote quote = promotionService.quoteForCheckout(
                1_000_000, 1, 2, 1, new java.util.Date(), new java.util.Date(),
                1L, "PRIVATE10", 99L);

        assertTrue(quote.voucherValid());
        assertEquals(2L, quote.selected().promotion().getId());
        assertEquals(100_000D, quote.selected().discount());
    }

    @Test
    void marksVoucherIneligibleWhenBookingDoesNotMeetMinimumAmount() {
        Promotion voucher = promotion(3L, "Mã giảm giá", 15D, "PUBLIC", "VOUCHER", "MINIMUM15");
        voucher.setMinimumOrderAmount(500_000D);
        when(promotionRepository.findAll()).thenReturn(List.of(voucher));

        List<PromotionService.CheckoutVoucherOption> options =
                promotionService.availableVoucherOptionsForCheckout(
                        100_000D, 1, 1, 1, new java.util.Date(), new java.util.Date(),
                        1L, 99L);

        assertEquals(1, options.size());
        assertFalse(options.get(0).eligible());
        assertFalse(options.get(0).selected());
        assertFalse(options.get(0).claimed());
    }

    private Promotion promotion(Long id, String name, Double percent, String visibility,
                                String type, String code) {
        return Promotion.builder()
                .id(id)
                .name(name)
                .discountPercent(percent)
                .discountType("PERCENT")
                .visibility(visibility)
                .type(type)
                .code(code)
                .status("ACTIVE")
                .build();
    }
}
