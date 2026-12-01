package com.votricuong.mayhotel.services;

import com.votricuong.mayhotel.documents.Invoice;
import com.votricuong.mayhotel.repositories.CustomerRepository;
import com.votricuong.mayhotel.repositories.InvoiceRepository;
import com.votricuong.mayhotel.repositories.LoyalCustomerRepository;
import com.votricuong.mayhotel.repositories.LoyaltyPolicyRepository;
import com.votricuong.mayhotel.repositories.PointTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class LoyaltyServiceTests {
    private CustomerRepository customerRepository;
    private PointTransactionRepository pointTransactionRepository;
    private MongoTemplate mongoTemplate;
    private LoyaltyService loyaltyService;

    @BeforeEach
    void setUp() {
        customerRepository = mock(CustomerRepository.class);
        pointTransactionRepository = mock(PointTransactionRepository.class);
        mongoTemplate = mock(MongoTemplate.class);
        loyaltyService = new LoyaltyService(
                customerRepository,
                mock(LoyalCustomerRepository.class),
                mock(LoyaltyPolicyRepository.class),
                pointTransactionRepository,
                mock(InvoiceRepository.class),
                mock(SequenceGeneratorService.class),
                mongoTemplate,
                mock(PromotionService.class));
    }

    @Test
    void doesNotAwardPointsBeforeCheckoutEvenWhenInvoiceIsPaid() {
        for (String status : new String[] {"In Use", "Paid", "Reserved"}) {
            Invoice invoice = Invoice.builder()
                    .id(123L)
                    .invoiceStatus(status)
                    .isPaid(true)
                    .totalAmount(500_000D)
                    .build();

            assertThat(loyaltyService.awardPointsForPaidInvoice(invoice)).isZero();
        }

        verifyNoInteractions(customerRepository, pointTransactionRepository, mongoTemplate);
    }
}
