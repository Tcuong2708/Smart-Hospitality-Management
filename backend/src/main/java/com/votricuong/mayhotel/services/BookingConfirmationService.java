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

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Slf4j
@Service
public class BookingConfirmationService {
    private static final ZoneId HOTEL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter ISSUE_DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final NumberFormat MONEY_FORMAT = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
    private static final Color NAVY = new Color(24, 48, 74);
    private static final Color MUTED = new Color(105, 117, 130);
    private static final Color SOFT_TEXT = new Color(76, 88, 101);
    private static final Color BORDER = new Color(216, 222, 229);
    private static final Color CREAM = new Color(247, 245, 239);
    private static final Color GOLD = new Color(178, 139, 34);
    private static final Color GREEN = new Color(22, 131, 72);
    private static final float PAGE_WIDTH = PDRectangle.A4.getWidth();
    private static final float PAGE_HEIGHT = PDRectangle.A4.getHeight();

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
        String phone = customer != null && hasText(customer.getPhone())
                ? customer.getPhone() : invoice.getPhone();
        String checkIn = formatDate(invoice.getCheckInDate() == null
                ? order.getExpectedIn() : invoice.getCheckInDate());
        String checkOut = formatDate(invoice.getCheckOutDate() == null
                ? order.getExpectedOut() : invoice.getCheckOutDate());
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PdfFonts fonts = loadFonts(document);
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                drawInvoice(stream, fonts, order, invoice, room, name, phone, checkIn, checkOut);
            }
            document.save(output);
            return output.toByteArray();
        }
    }

    private void drawInvoice(PDPageContentStream stream, PdfFonts fonts, BookingOrder order, Invoice invoice,
                            Room room, String name, String phone, String checkIn,
                            String checkOut) throws IOException {
        float left = 44;
        float right = PAGE_WIDTH - 44;
        float contentWidth = right - left;

        drawText(stream, fonts.bold(), "MAY HOTEL", left, 54, 22, NAVY, false);
        drawText(stream, fonts.regular(), "CN1: 140 Lê Trọng Tấn, TP. HCM", left, 78, 8.5f, MUTED, false);
        drawText(stream, fonts.regular(), "CN2: 86 Tân Hòa Đông, Q.6, TP. HCM", left, 92, 8.5f, MUTED, false);
        drawText(stream, fonts.regular(), "Hotline: 1800 9327 · Email: MayHotel.hotel@gmail.com",
                left, 106, 8.5f, MUTED, false);

        drawText(stream, fonts.bold(), "HÓA ĐƠN GTGT", right, 58, 18, NAVY, true);
        drawText(stream, fonts.bold(), "#HD-" + invoice.getId(), right, 84, 11,
                new Color(173, 57, 57), true);
        String issueDate = ISSUE_DATE_FORMAT.format(LocalDateTime.now(HOTEL_ZONE));
        drawText(stream, fonts.regular(), "Ngày xuất: " + issueDate, right, 103, 8.5f, MUTED, true);
        drawLine(stream, left, 125, right, 125, NAVY, 2);

        drawText(stream, fonts.bold(), "KHÁCH HÀNG", left, 153, 8.5f, NAVY, false);
        drawLine(stream, left, 160, left + 205, 160, BORDER, 0.7f);
        drawText(stream, fonts.bold(), fitText(safe(name), fonts.bold(), 195, 12),
                left, 181, 12, NAVY, false);
        drawText(stream, fonts.regular(), "SĐT: " + safe(phone), left, 199, 9.5f, SOFT_TEXT, false);
        drawText(stream, fonts.regular(), "Địa chỉ: Việt Nam", left, 216, 9.5f, SOFT_TEXT, false);

        drawText(stream, fonts.bold(), "THÔNG TIN LƯU TRÚ", right, 153, 8.5f, NAVY, true);
        drawLine(stream, right - 205, 160, right, 160, BORDER, 0.7f);
        drawText(stream, fonts.regular(), "Nhận phòng:", right - 104, 181, 9.5f, SOFT_TEXT, false);
        drawText(stream, fonts.bold(), checkIn, right, 181, 9.5f, NAVY, true);
        drawText(stream, fonts.regular(), "Trả phòng:", right - 104, 199, 9.5f, SOFT_TEXT, false);
        drawText(stream, fonts.bold(), checkOut, right, 199, 9.5f, NAVY, true);
        long nights = calculateNights(invoice, order);
        drawText(stream, fonts.regular(), "(" + nights + " đêm)", right, 217, 8.5f, new Color(53, 111, 158), true);
        drawLine(stream, left, 237, right, 237, BORDER, 0.8f);

        drawText(stream, fonts.bold(), "I. TIỀN PHÒNG LƯU TRÚ", left, 263, 9.5f, NAVY, false);
        float tableTop = 280;
        float headerHeight = 28;
        float rowHeight = 37;
        float[] columns = {left, left + 205, left + 275, left + 345, left + 443, right};
        drawRect(stream, left, tableTop, contentWidth, headerHeight, CREAM, BORDER, 0.8f);
        drawRect(stream, left, tableTop + headerHeight, contentWidth, rowHeight, Color.WHITE, BORDER, 0.8f);
        drawText(stream, fonts.bold(), "TÊN PHÒNG ĐẶT", columns[0] + 9, tableTop + 18, 7.3f, NAVY, false);
        drawCenteredText(stream, fonts.bold(), "SL", (columns[1] + columns[2]) / 2,
                tableTop + 18, 7.3f, NAVY);
        drawCenteredText(stream, fonts.bold(), "ĐÊM", (columns[2] + columns[3]) / 2,
                tableTop + 18, 7.3f, NAVY);
        drawText(stream, fonts.bold(), "ĐƠN GIÁ / ĐÊM", columns[4] - 8, tableTop + 18, 7.3f, NAVY, true);
        drawText(stream, fonts.bold(), "THÀNH TIỀN", right - 8, tableTop + 18, 7.3f, NAVY, true);
        for (int index = 1; index < columns.length - 1; index++) {
            drawLine(stream, columns[index], tableTop, columns[index], tableTop + headerHeight + rowHeight, BORDER, 0.5f);
        }

        double subtotal = amount(invoice.getSubtotal(), amount(invoice.getTotalAmount(), 0D));
        double unitPrice = subtotal / nights;
        drawText(stream, fonts.bold(), fitText(room == null ? "Chưa chọn phòng" : safe(room.getName()),
                        fonts.bold(), columns[1] - columns[0] - 18, 8.5f),
                columns[0] + 9, tableTop + headerHeight + 23, 8.5f, NAVY, false);
        drawCenteredText(stream, fonts.regular(), "1", (columns[1] + columns[2]) / 2,
                tableTop + headerHeight + 23, 8.5f, SOFT_TEXT);
        drawCenteredText(stream, fonts.regular(), Long.toString(nights), (columns[2] + columns[3]) / 2,
                tableTop + headerHeight + 23, 8.5f, SOFT_TEXT);
        drawText(stream, fonts.bold(), money(unitPrice) + " đ", columns[4] - 8,
                tableTop + headerHeight + 23, 8.2f, NAVY, true);
        drawText(stream, fonts.bold(), money(subtotal) + " đ", right - 8,
                tableTop + headerHeight + 23, 8.2f, NAVY, true);

        float totalTop = tableTop + headerHeight + rowHeight + 30;
        drawLine(stream, left, totalTop, right, totalTop, NAVY, 1.5f);
        drawText(stream, fonts.regular(), "Cảm ơn quý khách đã tin tưởng chọn May Hotel Luxury!",
                left, totalTop + 27, 8.5f, MUTED, false);

        float labelX = right - 218;
        float valueX = right - 8;
        float totalY = totalTop + 19;
        drawTotalRow(stream, fonts, "Tạm tính", money(subtotal) + " đ", labelX, valueX, totalY, SOFT_TEXT, NAVY);
        totalY += 17;
        double discount = amount(invoice.getDiscountAmount(), 0D);
        if (discount > 0) {
            String promotion = hasText(invoice.getPromotionCode())
                    ? "Khuyến mãi (" + invoice.getPromotionCode() + ")" : "Khuyến mãi và điểm";
            drawTotalRow(stream, fonts, promotion, "- " + money(discount) + " đ",
                    labelX, valueX, totalY, GREEN, GREEN);
            totalY += 17;
        }
        double taxable = amount(invoice.getTaxableAmount(), Math.max(0, subtotal - discount));
        drawTotalRow(stream, fonts, "Thành tiền trước thuế", money(taxable) + " đ",
                labelX, valueX, totalY, SOFT_TEXT, NAVY);
        totalY += 17;
        drawTotalRow(stream, fonts, "Thuế GTGT (10%)",
                money(amount(invoice.getTaxAmount(), 0D)) + " đ",
                labelX, valueX, totalY, SOFT_TEXT, NAVY);
        totalY += 24;
        drawText(stream, fonts.bold(), "TỔNG THANH TOÁN", valueX, totalY, 8.5f, NAVY, true);
        totalY += 28;
        drawText(stream, fonts.bold(), money(amount(invoice.getTotalAmount(), subtotal)) + " đ",
                valueX, totalY, 19, GOLD, true);

        float signatureTop = Math.max(totalTop + 150, totalY + 45);
        drawCenteredText(stream, fonts.bold(), "Khách hàng", left + 127, signatureTop, 9.5f, NAVY);
        drawCenteredText(stream, fonts.regular(), "(Ký, ghi rõ họ tên)",
                left + 127, signatureTop + 17, 8, MUTED);
        drawCenteredText(stream, fonts.bold(), "Nhân viên thu ngân", right - 127, signatureTop, 9.5f, NAVY);
        drawCenteredText(stream, fonts.regular(), "(Ký, đóng dấu)",
                right - 127, signatureTop + 17, 8, MUTED);
        drawLine(stream, left + 28, signatureTop + 67, left + 182, signatureTop + 67, BORDER, 0.7f);
        drawLine(stream, right - 182, signatureTop + 67, right - 28, signatureTop + 67, BORDER, 0.7f);
    }

    private void drawTotalRow(PDPageContentStream stream, PdfFonts fonts, String label, String value,
                              float labelX, float valueX, float top, Color labelColor,
                              Color valueColor) throws IOException {
        drawText(stream, fonts.regular(), label, labelX, top, 8.5f, labelColor, false);
        drawText(stream, fonts.bold(), value, valueX, top, 8.5f, valueColor, true);
    }

    private void drawCenteredText(PDPageContentStream stream, PDFont font, String value, float centerX,
                                  float top, float fontSize, Color color) throws IOException {
        String text = supportsUnicode(font) ? value : toAscii(value);
        float x = centerX - font.getStringWidth(text) / 2000f * fontSize;
        drawText(stream, font, value, x, top, fontSize, color, false);
    }

    private void drawText(PDPageContentStream stream, PDFont font, String value, float x, float top,
                          float fontSize, Color color, boolean rightAligned) throws IOException {
        String text = supportsUnicode(font) ? value : toAscii(value);
        float drawX = x;
        if (rightAligned) {
            drawX -= font.getStringWidth(text) / 1000f * fontSize;
        }
        stream.beginText();
        stream.setNonStrokingColor(color);
        stream.setFont(font, fontSize);
        stream.newLineAtOffset(drawX, PAGE_HEIGHT - top - fontSize);
        stream.showText(text);
        stream.endText();
    }

    private boolean supportsUnicode(PDFont font) {
        return !(font instanceof PDType1Font);
    }

    private String fitText(String value, PDFont font, float maxWidth, float fontSize) throws IOException {
        String text = supportsUnicode(font) ? value : toAscii(value);
        if (font.getStringWidth(text) / 1000f * fontSize <= maxWidth) return value;
        String shortened = text;
        while (!shortened.isEmpty() && font.getStringWidth(shortened + "...") / 1000f * fontSize > maxWidth) {
            shortened = shortened.substring(0, shortened.length() - 1);
        }
        return shortened + "...";
    }

    private void drawLine(PDPageContentStream stream, float x1, float top1, float x2, float top2,
                          Color color, float width) throws IOException {
        stream.setStrokingColor(color);
        stream.setLineWidth(width);
        stream.moveTo(x1, PAGE_HEIGHT - top1);
        stream.lineTo(x2, PAGE_HEIGHT - top2);
        stream.stroke();
    }

    private void drawRect(PDPageContentStream stream, float x, float top, float width, float height,
                          Color fill, Color border, float borderWidth) throws IOException {
        stream.setNonStrokingColor(fill);
        stream.setStrokingColor(border);
        stream.setLineWidth(borderWidth);
        stream.addRect(x, PAGE_HEIGHT - top - height, width, height);
        stream.fillAndStroke();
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

    private PdfFonts loadFonts(PDDocument document) {
        List<Path[]> fontPairs = List.of(
                new Path[]{Path.of("C:/Windows/Fonts/arial.ttf"), Path.of("C:/Windows/Fonts/arialbd.ttf")},
                new Path[]{Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"),
                        Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf")},
                new Path[]{Path.of("/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf"),
                        Path.of("/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf")});
        for (Path[] pair : fontPairs) {
            if (!Files.isRegularFile(pair[0])) continue;
            try (InputStream regularStream = Files.newInputStream(pair[0])) {
                PDFont regular = PDType0Font.load(document, regularStream);
                PDFont bold = regular;
                if (Files.isRegularFile(pair[1])) {
                    try (InputStream boldStream = Files.newInputStream(pair[1])) {
                        bold = PDType0Font.load(document, boldStream);
                    }
                }
                return new PdfFonts(regular, bold);
            } catch (IOException exception) {
                log.debug("Không thể tải font hóa đơn tại {}", pair[0], exception);
            }
        }
        return new PdfFonts(new PDType1Font(Standard14Fonts.FontName.HELVETICA),
                new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD));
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

    private double amount(Number value, double fallback) {
        return value == null ? fallback : value.doubleValue();
    }

    private long calculateNights(Invoice invoice, BookingOrder order) {
        java.util.Date checkIn = invoice.getCheckInDate() == null ? order.getExpectedIn() : invoice.getCheckInDate();
        java.util.Date checkOut = invoice.getCheckOutDate() == null ? order.getExpectedOut() : invoice.getCheckOutDate();
        if (checkIn == null || checkOut == null) return 1;
        long nights = java.time.temporal.ChronoUnit.DAYS.between(
                checkIn.toInstant().atZone(HOTEL_ZONE).toLocalDate(),
                checkOut.toInstant().atZone(HOTEL_ZONE).toLocalDate());
        return Math.max(nights, 1);
    }

    private String safe(String value) {
        return hasText(value) ? value : "Chua cap nhat";
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record PdfFonts(PDFont regular, PDFont bold) {
    }
}
