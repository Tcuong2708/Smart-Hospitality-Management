package com.votricuong.mayhotel.services;

import com.votricuong.mayhotel.documents.BookingOrder;
import com.votricuong.mayhotel.documents.Customer;
import com.votricuong.mayhotel.documents.Invoice;
import com.votricuong.mayhotel.repositories.BookingDetailRepository;
import com.votricuong.mayhotel.repositories.BookingOrderRepository;
import com.votricuong.mayhotel.repositories.CustomerRepository;
import com.votricuong.mayhotel.repositories.InvoiceRepository;
import com.votricuong.mayhotel.repositories.RoomRepository;
import com.votricuong.mayhotel.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class BookingConfirmationServiceTests {
    private BookingOrderRepository bookingOrderRepository;
    private BookingDetailRepository bookingDetailRepository;
    private InvoiceRepository invoiceRepository;
    private CustomerRepository customerRepository;
    private UserRepository userRepository;
    private RoomRepository roomRepository;
    private EmailService emailService;
    private BookingConfirmationService service;

    @BeforeEach
    void setUp() {
        bookingOrderRepository = mock(BookingOrderRepository.class);
        bookingDetailRepository = mock(BookingDetailRepository.class);
        invoiceRepository = mock(InvoiceRepository.class);
        customerRepository = mock(CustomerRepository.class);
        userRepository = mock(UserRepository.class);
        roomRepository = mock(RoomRepository.class);
        emailService = mock(EmailService.class);
        service = new BookingConfirmationService(bookingOrderRepository, bookingDetailRepository,
                invoiceRepository, customerRepository, userRepository, roomRepository, emailService);
    }

    @Test
    void sendsInvoicePdfOnceWhenPayAtHotelBookingIsConfirmed() {
        BookingOrder order = BookingOrder.builder().id(10L).customerId(20L).build();
        Customer customer = Customer.builder()
                .id(20L)
                .fullName("Nguyễn An")
                .email("guest@example.com")
                .build();
        Invoice invoice = Invoice.builder()
                .id(30L)
                .bookingId(10L)
                .guestName("Nguyễn An")
                .invoiceStatus("Pay at Hotel")
                .payMethod("PAY_AT_HOTEL")
                .depositStatus("NOT_REQUIRED")
                .totalAmount(1_100_000D)
                .build();
        when(bookingOrderRepository.findById(10L)).thenReturn(Optional.of(order));
        when(invoiceRepository.findByBookingId(10L)).thenReturn(List.of(invoice));
        when(customerRepository.findById(20L)).thenReturn(Optional.of(customer));

        assertThat(service.sendForBooking(10L)).isTrue();
        assertThat(service.sendForBooking(10L)).isFalse();

        ArgumentCaptor<byte[]> pdfCaptor = ArgumentCaptor.forClass(byte[].class);
        verify(emailService).sendBookingConfirmationEmail(
                eq("guest@example.com"), eq("Nguyễn An"), eq(10L), eq(30L), pdfCaptor.capture());
        assertThat(new String(pdfCaptor.getValue(), 0, 4, java.nio.charset.StandardCharsets.US_ASCII))
                .isEqualTo("%PDF");
        verify(invoiceRepository).save(argThat(saved -> Boolean.TRUE.equals(saved.getBookingConfirmationEmailSent())));
    }

    @Test
    void doesNotEmailBookingUntilPaymentConfirmsInvoice() {
        BookingOrder order = BookingOrder.builder().id(10L).customerId(20L).build();
        Invoice invoice = Invoice.builder()
                .id(30L)
                .bookingId(10L)
                .invoiceStatus("Awaiting Payment")
                .payMethod("VNPAY_DEPOSIT")
                .depositStatus("PENDING")
                .build();
        when(bookingOrderRepository.findById(10L)).thenReturn(Optional.of(order));
        when(invoiceRepository.findByBookingId(10L)).thenReturn(List.of(invoice));

        assertThat(service.sendForBooking(10L)).isFalse();

        verifyNoInteractions(emailService);
        verifyNoInteractions(customerRepository);
    }
}
