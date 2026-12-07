package com.votricuong.mayhotel.controllers;

import com.votricuong.mayhotel.services.PromotionService;
import com.votricuong.mayhotel.dto.BookingSession;
import com.votricuong.mayhotel.documents.Customer;
import com.votricuong.mayhotel.documents.Promotion;
import com.votricuong.mayhotel.documents.User;
import com.votricuong.mayhotel.repositories.CustomerRepository;
import jakarta.servlet.http.HttpSession;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@RestController
@RequestMapping("/booking")
public class BookingPromotionController {

    private final PromotionService promotionService;
    private final CustomerRepository customerRepository;

    public BookingPromotionController(PromotionService promotionService, CustomerRepository customerRepository) {
        this.promotionService = promotionService;
        this.customerRepository = customerRepository;
    }

    @GetMapping("/quote-voucher")
    public ResponseEntity<?> quoteVoucherFromSession(
            @RequestParam(value = "code", required = false) String code,
            @RequestParam(value = "ngayNhan", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate checkIn,
            @RequestParam(value = "ngayTra", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate checkOut,
            HttpSession session) {
        BookingSession booking = (BookingSession) session.getAttribute("CurrentBooking");
        if (booking == null || booking.getLoaiPhong() == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "valid", false, "discount", 0, "message", "Phiên đặt phòng đã hết."));
        }
        if (code == null || code.isBlank()) {
            return ResponseEntity.ok(Map.of("valid", true, "discount", 0, "message", ""));
        }
        LocalDate arrival = checkIn == null ? booking.getNgayNhan() : checkIn;
        LocalDate departure = checkOut == null ? booking.getNgayTra() : checkOut;
        if (arrival == null || departure == null || !departure.isAfter(arrival)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "valid", false, "discount", 0, "message", "Ngày lưu trú không hợp lệ."));
        }
        int nights = (int) ChronoUnit.DAYS.between(arrival, departure);
        double roomAmount = (booking.getLoaiPhong().getPrice() == null ? 0D : booking.getLoaiPhong().getPrice())
                * Math.max(1, booking.getSoLuong()) * nights;
        PromotionService.CheckoutQuote checkoutQuote = promotionService.quoteForCheckout(
                roomAmount, Math.max(1, booking.getSoLuong()), Math.max(1, booking.getGuestCount()), nights,
                new Date(), Date.from(arrival.atStartOfDay(ZoneId.systemDefault()).toInstant()),
                booking.getLoaiPhong().getMaLoai(), code.trim(), currentCustomerId(session));
        if (!checkoutQuote.voucherValid()) {
            return ResponseEntity.ok(Map.of("valid", false, "discount", 0,
                    "message", "Mã voucher không hợp lệ hoặc không đủ điều kiện."));
        }
        PromotionService.Quote quote = checkoutQuote.selected();
        boolean voucherSelected = quote.promotion() != null
                && quote.promotion().getId().equals(checkoutQuote.enteredVoucher().promotion().getId());
        String message = voucherSelected
                ? "Đã áp dụng một ưu đãi duy nhất: " + quote.promotion().getCode() + "."
                : "Mã hợp lệ, nhưng ưu đãi tự động " + quote.promotion().getName()
                        + " giảm nhiều hơn. Chỉ áp dụng một ưu đãi, không cộng dồn.";
        return ResponseEntity.ok(Map.of(
                "valid", true,
                "discount", quote.discount(),
                "promotionId", quote.promotion().getId(),
                "promotionName", quote.promotion().getName(),
                "voucherSelected", voucherSelected,
                "message", message));
    }

    @GetMapping("/available-vouchers")
    public ResponseEntity<?> availableVouchers(
            @RequestParam(value = "ngayNhan", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate checkIn,
            @RequestParam(value = "ngayTra", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate checkOut,
            HttpSession session) {
        BookingSession booking = (BookingSession) session.getAttribute("CurrentBooking");
        if (booking == null || booking.getLoaiPhong() == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false, "message", "Phiên đặt phòng đã hết."));
        }

        LocalDate arrival = checkIn == null ? booking.getNgayNhan() : checkIn;
        LocalDate departure = checkOut == null ? booking.getNgayTra() : checkOut;
        if (arrival == null || departure == null || !departure.isAfter(arrival)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false, "message", "Ngày lưu trú không hợp lệ."));
        }
        int nights = (int) ChronoUnit.DAYS.between(arrival, departure);
        double roomAmount = (booking.getLoaiPhong().getPrice() == null ? 0D
                : booking.getLoaiPhong().getPrice())
                * Math.max(1, booking.getSoLuong()) * nights;
        Long customerId = currentCustomerId(session);
        List<Map<String, Object>> options = new ArrayList<>();
        for (PromotionService.CheckoutVoucherOption voucher
                : promotionService.availableVoucherOptionsForCheckout(
                        roomAmount, Math.max(1, booking.getSoLuong()),
                        Math.max(1, booking.getGuestCount()), nights, new Date(),
                        Date.from(arrival.atStartOfDay(ZoneId.systemDefault()).toInstant()),
                        booking.getLoaiPhong().getMaLoai(), customerId)) {
            Promotion promotion = voucher.promotion();
            Map<String, Object> option = new LinkedHashMap<>();
            option.put("id", promotion.getId());
            option.put("code", promotion.getCode());
            option.put("name", promotion.getName());
            option.put("description", promotion.getDescription());
            option.put("discountType", promotion.getDiscountType());
            option.put("discountPercent", promotion.getDiscountPercent());
            option.put("discountAmount", promotion.getDiscountAmount());
            option.put("minimumOrderAmount", promotion.getMinimumOrderAmount());
            option.put("endDate", promotion.getEndDate() == null ? null
                    : promotion.getEndDate().toInstant().atZone(ZoneId.of("Asia/Ho_Chi_Minh"))
                    .toLocalDate().toString());
            option.put("visibility", promotion.getVisibility());
            option.put("eligible", voucher.eligible());
            option.put("selected", voucher.selected());
            option.put("claimed", voucher.claimed());
            option.put("claimable", customerId != null && !voucher.claimed()
                    && !"PRIVATE".equalsIgnoreCase(promotion.getVisibility()));
            options.add(option);
        }
        return ResponseEntity.ok(Map.of("success", true, "data", options));
    }

    @PostMapping("/quote-voucher")
    public ResponseEntity<?> quoteVoucher(@RequestBody QuoteRequest request, HttpSession session) {
        if (request.roomAmount() < 0 || request.roomCount() < 1 || request.guestCount() < 1
                || request.nights() < 1 || request.stayDate() == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Thông tin lưu trú hoặc giá phòng không hợp lệ."));
        }

        PromotionService.CheckoutQuote checkoutQuote = promotionService.quoteForCheckout(
                request.roomAmount(), request.roomCount(), request.guestCount(), request.nights(),
                request.bookingDate() == null ? new Date() : request.bookingDate(), request.stayDate(),
                request.roomTypeId(), request.voucherCode(), currentCustomerId(session));
        PromotionService.Quote quote = checkoutQuote.selected();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("success", true);
        data.put("promotionId", quote.promotion() == null ? null : quote.promotion().getId());
        data.put("promotionCode", quote.promotion() == null ? null : quote.promotion().getCode());
        data.put("promotionName", quote.promotion() == null ? null : quote.promotion().getName());
        data.put("discount", quote.discount());
        data.put("status", quote.status());
        data.put("voucherValid", request.voucherCode() == null || request.voucherCode().isBlank()
                || checkoutQuote.voucherValid());
        return ResponseEntity.ok(data);
    }

    public record QuoteRequest(double roomAmount, int roomCount, int guestCount, int nights,
                               Date bookingDate, Date stayDate, Long roomTypeId, String voucherCode) {
    }

    private Long currentCustomerId(HttpSession session) {
        Object value = session.getAttribute("user");
        if (!(value instanceof User user) || user.getId() == null) return null;
        Customer customer = customerRepository.findFirstByUserIdOrderByIdAsc(user.getId()).orElse(null);
        return customer == null ? null : customer.getId();
    }
}
