package com.votricuong.mayhotel.services;

import com.votricuong.mayhotel.documents.BookingDetail;
import com.votricuong.mayhotel.documents.BookingOrder;
import com.votricuong.mayhotel.documents.Customer;
import com.votricuong.mayhotel.documents.Invoice;
import com.votricuong.mayhotel.documents.Room;
import com.votricuong.mayhotel.documents.User;
import com.votricuong.mayhotel.repositories.BookingDetailRepository;
import com.votricuong.mayhotel.repositories.BookingOrderRepository;
import com.votricuong.mayhotel.repositories.CustomerRepository;
import com.votricuong.mayhotel.repositories.InvoiceRepository;
import com.votricuong.mayhotel.repositories.RoomRepository;
import com.votricuong.mayhotel.repositories.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Slf4j
@Service
public class BookingConfirmationService {
    private static final ZoneId HOTEL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final NumberFormat MONEY_FORMAT = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));

    private final BookingOrderRepository bookingOrderRepository;
    private final BookingDetailRepository bookingDetailRepository;
    private final InvoiceRepository invoiceRepository;
    private final CustomerRepository customerRepository;
    private final UserRepository userRepository;
    private final RoomRepository roomRepository;
    private final EmailService emailService;

    public BookingConfirmationService(BookingOrderRepository bookingOrderRepository,
                                      BookingDetailRepository bookingDetailRepository,
                                      InvoiceRepository invoiceRepository,
                                      CustomerRepository customerRepository,
                                      UserRepository userRepository,
                                      RoomRepository roomRepository,
                                      EmailService emailService) {
        this.bookingOrderRepository = bookingOrderRepository;
        this.bookingDetailRepository = bookingDetailRepository;
        this.invoiceRepository = invoiceRepository;
        this.customerRepository = customerRepository;
        this.userRepository = userRepository;
        this.roomRepository = roomRepository;
        this.emailService = emailService;
    }

    public synchronized boolean sendForBooking(Long bookingId) {
        if (bookingId == null) return false;
        BookingOrder order = bookingOrderRepository.findById(bookingId).orElse(null);
        if (order == null) return false;
        Invoice invoice = invoiceRepository.findByBookingId(bookingId).stream().findFirst().orElse(null);
        if (invoice == null || !OnlineBookingPolicy.isConfirmedForCheckIn(invoice)
                || Boolean.TRUE.equals(invoice.getBookingConfirmationEmailSent())) {
            return false;
        }

        Customer customer = order.getCustomerId() == null
                ? null : customerRepository.findById(order.getCustomerId()).orElse(null);
        String email = resolveEmail(customer, invoice);
        if (email == null) {
            log.info("Không gửi email xác nhận booking {} vì khách hàng chưa có email đăng ký", bookingId);
            return false;
        }

        try {
            byte[] pdf = createInvoicePdf(order, invoice, customer);
            String customerName = customer != null && hasText(customer.getFullName())
                    ? customer.getFullName()
                    : invoice.getGuestName() == null ? "Quý khách" : invoice.getGuestName();
            emailService.sendBookingConfirmationEmail(email, customerName, bookingId, invoice.getId(), pdf);
            invoice.setBookingConfirmationEmailSent(true);
            invoiceRepository.save(invoice);
            return true;
        } catch (RuntimeException | IOException exception) {
            log.error("Gửi email xác nhận booking {} thất bại; có thể thử lại khi nhận callback thanh toán", bookingId,
                    exception);
            return false;
        }
    }

    private String resolveEmail(Customer customer, Invoice invoice) {
        Long userId = customer != null && customer.getUserId() != null
                ? customer.getUserId() : invoice.getUserId();
        if (userId != null) {
            Optional<User> user = userRepository.findById(userId);
            if (user.isPresent() && hasText(user.get().getEmail())) return user.get().getEmail().trim();
        }
        if (customer != null && hasText(customer.getEmail())) return customer.getEmail().trim();
        return null;
    }

    private byte[] createInvoicePdf(BookingOrder order, Invoice invoice, Customer customer) throws IOException {
        Room room = findRoom(order, invoice);
        String name = customer != null && hasText(customer.getFullName())
                ? customer.getFullName() : invoice.getGuestName();
        String email = resolveEmail(customer, invoice);
        String checkIn = formatDate(invoice.getCheckInDate() == null
                ? order.getExpectedIn() : invoice.getCheckInDate());
        String checkOut = formatDate(invoice.getCheckOutDate() == null
                ? order.getExpectedOut() : invoice.getCheckOutDate());
        List<String> lines = new ArrayList<>();
        lines.add("MAY HOTEL - HOA DON DAT PHONG");
        lines.add("Ma hoa don: " + invoice.getId());
        lines.add("Ma dat phong: " + order.getId());
        lines.add("Khach hang: " + safe(name));
        lines.add("Email: " + safe(email));
        lines.add("Dien thoai: " + safe(customer != null ? customer.getPhone() : invoice.getPhone()));
        lines.add("Phong: " + (room == null ? "Chua xep phong" : safe(room.getName())));
        lines.add("Nhan phong: " + checkIn + "    Tra phong: " + checkOut);
        lines.add("Tam tinh: " + money(invoice.getSubtotal() == null
                ? invoice.getTotalAmount() : invoice.getSubtotal()) + " VND");
        lines.add("Giam gia: " + money(invoice.getDiscountAmount()) + " VND");
        lines.add("Thue VAT: " + money(invoice.getTaxAmount()) + " VND");
        lines.add("Tong tien: " + money(invoice.getTotalAmount()) + " VND");
        lines.add("Da thanh toan: " + money(invoice.getDepositPaidAmount()) + " VND");
        lines.add("Con lai: " + money(invoice.getRemainingAmount()) + " VND");
        lines.add("Phuong thuc: " + safe(invoice.getPayMethod()));
        lines.add("Trang thai: " + safe(invoice.getInvoiceStatus()));
        lines.add("Cam on quy khach da lua chon MAY HOTEL.");

        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDFont font = loadFont(document);
            boolean unicodeFont = font != null;
            if (!unicodeFont) font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                float y = page.getMediaBox().getHeight() - 60;
                for (int index = 0; index < lines.size(); index++) {
                    stream.beginText();
                    stream.setFont(font, index == 0 ? 16 : 11);
                    stream.newLineAtOffset(52, y);
                    String text = unicodeFont ? lines.get(index) : toAscii(lines.get(index));
                    stream.showText(text);
                    stream.endText();
                    y -= index == 0 ? 34 : 24;
                }
            }
            document.save(output);
            return output.toByteArray();
        }
    }

    private Room findRoom(BookingOrder order, Invoice invoice) {
        if (invoice.getRoomId() != null) {
            Room room = roomRepository.findById(invoice.getRoomId()).orElse(null);
            if (room != null) return room;
        }
        if (order.getId() == null) return null;
        return bookingDetailRepository.findByBookingId(order.getId()).stream()
                .map(BookingDetail::getRoomId)
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .flatMap(roomRepository::findById)
                .orElse(null);
    }

    private PDFont loadFont(PDDocument document) {
        List<Path> paths = List.of(
                Path.of("C:/Windows/Fonts/arial.ttf"),
                Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"),
                Path.of("/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf"));
        for (Path path : paths) {
            if (!Files.isRegularFile(path)) continue;
            try (InputStream input = Files.newInputStream(path)) {
                return PDType0Font.load(document, input);
            } catch (IOException exception) {
                log.debug("Không thể tải font PDF tại {}", path, exception);
            }
        }
        return null;
    }

    private String toAscii(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replace("đ", "d").replace("Đ", "D");
        return normalized.replaceAll("\\p{M}", "")
                .replaceAll("[^\\x20-\\x7E]", "?");
    }

    private String formatDate(java.util.Date date) {
        return date == null ? "Chua xac dinh"
                : DATE_FORMAT.format(date.toInstant().atZone(HOTEL_ZONE).toLocalDate());
    }

    private String money(Number amount) {
        return MONEY_FORMAT.format(amount == null ? 0 : amount.longValue());
    }

    private String safe(String value) {
        return hasText(value) ? value : "Chua cap nhat";
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
