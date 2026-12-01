package com.votricuong.mayhotel.controllers.api;

import com.votricuong.mayhotel.documents.BookingOrder;
import com.votricuong.mayhotel.documents.Invoice;
import com.votricuong.mayhotel.documents.Service;
import com.votricuong.mayhotel.documents.ServiceTicket;
import com.votricuong.mayhotel.documents.Customer;
import com.votricuong.mayhotel.documents.OtpCode;
import com.votricuong.mayhotel.documents.User;
import com.votricuong.mayhotel.dto.ApiResponse;
import com.votricuong.mayhotel.repositories.BookingDetailRepository;
import com.votricuong.mayhotel.repositories.BookingOrderRepository;
import com.votricuong.mayhotel.repositories.InvoiceRepository;
import com.votricuong.mayhotel.repositories.ServiceRepository;
import com.votricuong.mayhotel.repositories.ServiceTicketRepository;
import com.votricuong.mayhotel.repositories.CustomerRepository;
import com.votricuong.mayhotel.repositories.OtpCodeRepository;
import com.votricuong.mayhotel.repositories.UserRepository;
import com.votricuong.mayhotel.services.SequenceGeneratorService;
import com.votricuong.mayhotel.services.MobileTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Collections;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

class MobileApiControllerTests {

    private BookingOrderRepository bookingOrderRepository;
    private InvoiceRepository invoiceRepository;
    private ServiceRepository serviceRepository;
    private ServiceTicketRepository serviceTicketRepository;
    private FakeSequenceGeneratorService sequenceGeneratorService;
    private MobileTokenService mobileTokenService;
    private CustomerRepository customerRepository;
    private BookingDetailRepository bookingDetailRepository;
    private UserRepository userRepository;
    private OtpCodeRepository otpCodeRepository;
    private MobileApiController controller;

    @BeforeEach
    void setUp() {
        bookingOrderRepository = mock(BookingOrderRepository.class);
        invoiceRepository = mock(InvoiceRepository.class);
        serviceRepository = mock(ServiceRepository.class);
        serviceTicketRepository = mock(ServiceTicketRepository.class);
        sequenceGeneratorService = new FakeSequenceGeneratorService();
        mobileTokenService = mock(MobileTokenService.class);
        customerRepository = mock(CustomerRepository.class);
        userRepository = mock(UserRepository.class);
        otpCodeRepository = mock(OtpCodeRepository.class);
        bookingDetailRepository = mock(BookingDetailRepository.class);
        controller = new MobileApiController(
                null, serviceRepository, invoiceRepository, userRepository, null, otpCodeRepository, null,
                bookingOrderRepository, bookingDetailRepository,
                serviceTicketRepository, customerRepository, sequenceGeneratorService, null, null, null, mobileTokenService, null, null);
        when(bookingDetailRepository.findByBookingId(88L)).thenReturn(Collections.emptyList());
        when(mobileTokenService.verifyAuthorization("Bearer customer"))
                .thenReturn(new MobileTokenService.Claims(5L, 5L, "CUSTOMER", Long.MAX_VALUE));
        when(customerRepository.findByUserId(5L))
                .thenReturn(List.of(Customer.builder().id(77L).userId(5L).build()));
    }

    @Test
    void publicMobileRegistrationAlwaysCreatesACustomerRoleAfterVerifiedOtp() {
        OtpCode verifiedOtp = OtpCode.builder()
                .identifier("guest@example.com")
                .code("123456")
                .createdAt(new Date())
                .verifiedAt(new Date())
                .build();
        when(otpCodeRepository.findTopByIdentifierOrderByCreatedAtDesc("guest@example.com"))
                .thenReturn(Optional.of(verifiedOtp));
        sequenceGeneratorService.enqueue("users_sequence", 120L);
        sequenceGeneratorService.enqueue("customers_sequence", 220L);
        when(userRepository.save(org.mockito.ArgumentMatchers.any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ResponseEntity<Map<String, Object>> response = controller.register(Map.of(
                "TenDangNhap", "guest_2026",
                "MatKhau", "Khach1234",
                "HoTen", "Nguyễn Văn Khách",
                "Email", "guest@example.com",
                "SoDienThoai", "0901234567",
                "DiaChi", "TP. Hồ Chí Minh",
                "QuocTich", "Việt Nam",
                "RoleID", 3));

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).containsEntry("roleId", 5);
        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        assertThat(userCaptor.getValue().getRoleId()).isEqualTo(5L);
        verify(otpCodeRepository).delete(verifiedOtp);
    }

    @Test
    void rejectsNonServiceStaffFromServiceTicketQueue() {
        when(mobileTokenService.verifyAuthorization("Bearer customer"))
                .thenReturn(new MobileTokenService.Claims(5L, 5L, "CUSTOMER", Long.MAX_VALUE));

        ResponseEntity<?> response = controller.getServiceTicketsForStaff("Bearer customer");

        assertThat(response.getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void onlyCompletesVerificationAfterEveryGuestIsVerified() {
        BookingOrder booking = BookingOrder.builder()
                .id(88L)
                .customerId(77L)
                .guestCount(2)
                .verifiedGuestCount(0)
                .isFaceVerified(false)
                .build();
        when(bookingOrderRepository.findById(88L)).thenReturn(Optional.of(booking));

        ResponseEntity<ApiResponse<Map<String, Object>>> first = controller.checkinAIAndNFC("Bearer customer", Map.of(
                "bookingId", 88,
                "guestIndex", 0,
                "cccdData", "CCCD-A",
                "faceMatched", true,
                "faceSimilarity", 98.5));

        assertThat(first.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(first.getBody().getData())
                .containsEntry("verifiedGuestCount", 1)
                .containsEntry("requiredGuestCount", 2)
                .containsEntry("allGuestsVerified", false);
        assertThat(booking.getIsFaceVerified()).isFalse();

        ResponseEntity<ApiResponse<Map<String, Object>>> second = controller.checkinAIAndNFC("Bearer customer", Map.of(
                "bookingId", 88,
                "guestIndex", 1,
                "cccdData", "CCCD-B",
                "faceMatched", true,
                "faceSimilarity", 97.2));

        assertThat(second.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(second.getBody().getData())
                .containsEntry("verifiedGuestCount", 2)
                .containsEntry("requiredGuestCount", 2)
                .containsEntry("allGuestsVerified", true);
        assertThat(booking.getIsFaceVerified()).isTrue();
    }

    @Test
    void rejectsUsingTheSameIdentityForAnotherGuest() {
        BookingOrder booking = BookingOrder.builder().id(88L).customerId(77L).guestCount(2).build();
        when(bookingOrderRepository.findById(88L)).thenReturn(Optional.of(booking));

        controller.checkinAIAndNFC("Bearer customer", Map.of(
                "bookingId", 88, "guestIndex", 0, "cccdData", "SAME-CCCD",
                "faceMatched", true, "faceSimilarity", 98.0));
        ResponseEntity<ApiResponse<Map<String, Object>>> duplicate = controller.checkinAIAndNFC("Bearer customer", Map.of(
                "bookingId", 88, "guestIndex", 1, "cccdData", "SAME-CCCD",
                "faceMatched", true, "faceSimilarity", 98.0));

        assertThat(duplicate.getStatusCode().is4xxClientError()).isTrue();
        assertThat(duplicate.getBody().getMessage()).contains("đã được dùng");
        assertThat(booking.getVerifiedGuestCount()).isEqualTo(1);
        assertThat(booking.getIsFaceVerified()).isFalse();
    }

    @Test
    void rejectsCheckInWhenFaceMatchDoesNotReachTheThreshold() {
        BookingOrder booking = BookingOrder.builder()
                .id(88L)
                .customerId(77L)
                .guestCount(1)
                .build();
        when(bookingOrderRepository.findById(88L)).thenReturn(Optional.of(booking));

        ResponseEntity<ApiResponse<Map<String, Object>>> response = controller.checkinAIAndNFC(
                "Bearer customer",
                Map.of(
                        "bookingId", 88,
                        "guestIndex", 0,
                        "cccdData", "CCCD-A",
                        "faceMatched", false,
                        "faceSimilarity", 42.0));

        assertThat(response.getStatusCode().is4xxClientError()).isTrue();
        assertThat(response.getBody().getMessage()).contains("60%");
        assertThat(booking.getVerifiedGuestCount()).isNull();
    }

    @Test
    void returnsVerificationProgressOnlyForTheAuthenticatedCustomer() {
        BookingOrder booking = BookingOrder.builder()
                .id(88L)
                .customerId(77L)
                .guestCount(2)
                .verifiedGuestCount(1)
                .isFaceVerified(false)
                .status("Reserved")
                .build();
        when(bookingOrderRepository.findById(88L)).thenReturn(Optional.of(booking));

        ResponseEntity<ApiResponse<Map<String, Object>>> response =
                controller.getVerificationStatus("Bearer customer", 88L);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody().getData())
                .containsEntry("requiredGuestCount", 2)
                .containsEntry("verifiedGuestCount", 1)
                .containsEntry("isFaceVerified", false);
    }

    @Test
    void storesMultipleServicesAndUpdatesOneInvoiceOnce() {
        BookingOrder booking = BookingOrder.builder()
                .id(88L)
                .customerId(77L)
                .status("Đang ở")
                .build();
        Invoice invoice = Invoice.builder()
                .id(58L)
                .bookingId(88L)
                .totalAmount(1_000_000.0)
                .build();
        Service motorbike = Service.builder().id(1L).name("Thuê xe máy").price(150_000.0).build();
        Service water = Service.builder().id(2L).name("Nước suối").price(10_000.0).build();

        when(bookingOrderRepository.findById(88L)).thenReturn(Optional.of(booking));
        when(invoiceRepository.findByBookingId(88L)).thenReturn(List.of(invoice));
        when(serviceRepository.findById(1L)).thenReturn(Optional.of(motorbike));
        when(serviceRepository.findById(2L)).thenReturn(Optional.of(water));
        sequenceGeneratorService.enqueue("service_tickets_sequence", 101L, 102L);

        ResponseEntity<ApiResponse<Map<String, Object>>> response = controller.orderServiceBatch("Bearer customer", Map.of(
                "bookingId", 88,
                "items", List.of(
                        Map.of("serviceId", 1, "quantity", 1),
                        Map.of("serviceId", 2, "quantity", 3))));

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody().getData())
                .containsEntry("invoiceId", 58L)
                .containsEntry("serviceTotal", 180_000.0)
                .containsEntry("invoiceTotal", 1_180_000.0)
                .containsKeys("requestGroupId", "orderedAt");
        assertThat((List<?>) response.getBody().getData().get("items")).hasSize(2);
        assertThat(invoice.getTotalAmount()).isEqualTo(1_180_000.0);

        verify(serviceTicketRepository).saveAll(org.mockito.ArgumentMatchers.argThat(saved -> {
            List<ServiceTicket> tickets = new java.util.ArrayList<>();
            saved.forEach(tickets::add);
            return tickets.size() == 2
                    && tickets.get(0).getServiceId().equals(1L)
                    && tickets.get(1).getServiceId().equals(2L)
                    && tickets.get(0).getRequestGroupId() != null
                    && tickets.get(0).getRequestGroupId().equals(tickets.get(1).getRequestGroupId())
                    && tickets.get(0).getOrderedAt() != null
                    && tickets.get(0).getOrderedAt().equals(tickets.get(1).getOrderedAt());
        }));
        verify(invoiceRepository).save(invoice);
    }

    @Test
    void serviceStaffCanCreateAStandaloneWalkInServiceInvoice() {
        when(mobileTokenService.verifyAuthorization("Bearer service-staff"))
                .thenReturn(new MobileTokenService.Claims(6L, 6L, "SERVICE_STAFF", Long.MAX_VALUE));
        sequenceGeneratorService.enqueue("invoices_sequence", 500L);
        sequenceGeneratorService.enqueue("service_tickets_sequence", 501L);
        when(serviceRepository.findById(12L))
                .thenReturn(Optional.of(Service.builder().id(12L).name("Giặt ủi").price(120_000D).build()));

        ResponseEntity<?> response = controller.createServiceStaffOrder("Bearer service-staff", Map.of(
                "guestName", "Nguyễn Văn Khách",
                "phone", "0901234567",
                "items", List.of(Map.of("serviceId", 12, "quantity", 1))));

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        ApiResponse<?> body = (ApiResponse<?>) response.getBody();
        Map<?, ?> data = (Map<?, ?>) body.getData();
        assertThat(data.get("invoiceId")).isEqualTo(500L);
        assertThat(data.get("guestName")).isEqualTo("Nguyễn Văn Khách");
        assertThat(data.get("roomName")).isEqualTo("Khách vãng lai");
        assertThat(data.get("serviceTotal")).isEqualTo(120_000D);
        ArgumentCaptor<Invoice> invoiceCaptor = ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceRepository).save(invoiceCaptor.capture());
        assertThat(invoiceCaptor.getValue().getBookingId()).isNull();
        assertThat(invoiceCaptor.getValue().getGuestName()).isEqualTo("Nguyễn Văn Khách");
        assertThat(invoiceCaptor.getValue().getTotalAmount()).isEqualTo(120_000D);
        verify(serviceTicketRepository).saveAll(org.mockito.ArgumentMatchers.argThat(saved -> {
            List<ServiceTicket> tickets = new java.util.ArrayList<>();
            saved.forEach(tickets::add);
            return tickets.size() == 1
                    && tickets.get(0).getInvoiceId().equals(500L)
                    && tickets.get(0).getGuestName().equals("Nguyễn Văn Khách")
                    && tickets.get(0).getBookingSource().equals("WALK_IN");
        }));
    }

    @Test
    void serviceStaffCanOrderForAChatbotBookingWithoutCustomerLogin() {
        when(mobileTokenService.verifyAuthorization("Bearer service-staff"))
                .thenReturn(new MobileTokenService.Claims(6L, 6L, "SERVICE_STAFF", Long.MAX_VALUE));
        BookingOrder booking = BookingOrder.builder()
                .id(88L)
                .customerId(77L)
                .bookingSource("CHATBOT")
                .status("Đang lưu trú")
                .build();
        Customer customer = Customer.builder()
                .id(77L)
                .fullName("Khách chatbot")
                .phone("0901234567")
                .build();
        Invoice invoice = Invoice.builder()
                .id(58L)
                .bookingId(88L)
                .totalAmount(1_000_000D)
                .guestName("Khách chatbot")
                .phone("0901234567")
                .build();
        when(bookingOrderRepository.findById(88L)).thenReturn(Optional.of(booking));
        when(customerRepository.findById(77L)).thenReturn(Optional.of(customer));
        when(invoiceRepository.findByBookingId(88L)).thenReturn(List.of(invoice));
        when(serviceRepository.findById(12L))
                .thenReturn(Optional.of(Service.builder().id(12L).name("Giặt ủi").price(120_000D).build()));
        sequenceGeneratorService.enqueue("service_tickets_sequence", 502L);

        ResponseEntity<?> response = controller.createServiceStaffOrder("Bearer service-staff", Map.of(
                "bookingId", 88,
                "items", List.of(Map.of("serviceId", 12, "quantity", 1))));

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(invoice.getTotalAmount()).isEqualTo(1_120_000D);
        verify(serviceTicketRepository).saveAll(org.mockito.ArgumentMatchers.argThat(saved -> {
            List<ServiceTicket> tickets = new java.util.ArrayList<>();
            saved.forEach(tickets::add);
            return tickets.size() == 1
                    && tickets.get(0).getBookingId().equals(88L)
                    && tickets.get(0).getInvoiceId().equals(58L)
                    && tickets.get(0).getBookingSource().equals("CHATBOT");
        }));
    }

    private static class FakeSequenceGeneratorService extends SequenceGeneratorService {
        private final Map<String, Deque<Long>> sequences = new HashMap<>();

        private FakeSequenceGeneratorService() {
            super(null);
        }

        private void enqueue(String sequenceName, Long... values) {
            Deque<Long> queue = sequences.computeIfAbsent(sequenceName, ignored -> new ArrayDeque<>());
            Collections.addAll(queue, values);
        }

        @Override
        public long generateSequence(String sequenceName) {
            Deque<Long> queue = sequences.get(sequenceName);
            if (queue == null || queue.isEmpty()) {
                throw new AssertionError("No test sequence values configured for " + sequenceName);
            }
            return queue.removeFirst();
        }
    }
}
