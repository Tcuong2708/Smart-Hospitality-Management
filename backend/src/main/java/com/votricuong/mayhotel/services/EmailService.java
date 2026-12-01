package com.votricuong.mayhotel.services;

import jakarta.mail.internet.MimeMessage;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Service
public class EmailService {

    private final JavaMailSender mailSender;

    public EmailService(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    /**
     * Hàm gửi email OTP cho khách hàng.
     * <br>
     * Dựa theo quy tắc đặt tên: Động từ + danh từ (sendOtpEmail). 
     * Lưu ý: Hiện tại hệ thống đang giả lập in ra màn hình. Khi có Gmail cấu hình, hàm này sẽ tự động gọi gửi email thật.
     * 
     * @param toEmail Địa chỉ email người nhận
     * @param otp Mã OTP gồm 6 chữ số
     */
    public void sendOtpEmail(String toEmail, String otp) {
        // [NOTE]: Bạn hãy cấu hình Gmail trong application.properties
        // spring.mail.username=your_email@gmail.com
        // spring.mail.password=your_app_password
        
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setTo(toEmail);
            message.setSubject("Mã OTP Đăng Ký Tài Khoản - MAY HOTEL");
            message.setText("Chào bạn,\n\nMã OTP của bạn là: " + otp + "\nMã này có hiệu lực trong vòng 5 phút.\n\nTrân trọng,\nMAY HOTEL");
            
            // Bỏ comment dòng dưới để gửi email thật (Yêu cầu cấu hình properties)
            mailSender.send(message);
            
        } catch (Exception e) {
            throw new IllegalStateException("Không thể gửi email OTP.", e);
        }
    }

    public void sendBookingConfirmationEmail(String toEmail, String customerName, Long bookingId,
                                             Long invoiceId, byte[] invoicePdf) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setTo(toEmail);
            helper.setSubject("Xác nhận đặt phòng thành công - MAY HOTEL #" + bookingId);
            helper.setText("Xin chào " + customerName + ",\n\n"
                    + "Đặt phòng của quý khách đã được xác nhận thành công.\n"
                    + "Mã đặt phòng: " + bookingId + "\n"
                    + "Mã hóa đơn: " + invoiceId + "\n\n"
                    + "Hóa đơn PDF được đính kèm trong email này. Vui lòng lưu lại để đối chiếu khi nhận phòng.\n\n"
                    + "Trân trọng,\nMAY HOTEL", false);
            helper.addAttachment("hoa-don-dat-phong-" + bookingId + ".pdf",
                    new ByteArrayResource(invoicePdf), "application/pdf");
            mailSender.send(message);
        } catch (Exception exception) {
            throw new IllegalStateException("Không thể gửi email xác nhận đặt phòng.", exception);
        }
    }
}
