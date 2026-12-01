package com.votricuong.mayhotel.documents;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Date;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "invoices")
public class Invoice {

    public static final String SEQUENCE_NAME = "invoices";

    @Id
    private Long id;

    @org.springframework.data.mongodb.core.mapping.Field("booking_id")
    private Long bookingId;
    
    @org.springframework.data.mongodb.core.mapping.Field("staff_id")
    private Long staffId;
    
    @org.springframework.data.mongodb.core.mapping.Field("promo_id")
    private Long promoId;

    @org.springframework.data.mongodb.core.mapping.Field("promotion_code")
    private String promotionCode;

    @org.springframework.data.mongodb.core.mapping.Field("promotion_discount")
    private Double promotionDiscount;

    @org.springframework.data.mongodb.core.mapping.Field("gross_amount")
    private Double grossAmount;

    /** Price snapshot. Legacy invoices keep these fields null and retain their old total. */
    @org.springframework.data.mongodb.core.mapping.Field("subtotal")
    private Double subtotal;

    @org.springframework.data.mongodb.core.mapping.Field("discount_amount")
    private Double discountAmount;

    @org.springframework.data.mongodb.core.mapping.Field("taxable_amount")
    private Double taxableAmount;

    @org.springframework.data.mongodb.core.mapping.Field("tax_rate")
    private Double taxRate;

    @org.springframework.data.mongodb.core.mapping.Field("tax_amount")
    private Double taxAmount;

    @org.springframework.data.mongodb.core.mapping.Field("created_at")
    private Date createdAt;
    
    @org.springframework.data.mongodb.core.mapping.Field("total_amount")
    private Double totalAmount;
    
    @org.springframework.data.mongodb.core.mapping.Field("pay_method")
    private String payMethod;
    
    @org.springframework.data.mongodb.core.mapping.Field("invoice_status")
    private String invoiceStatus;
    
    private String note;

    private String guestName;
    private String phone;

    @org.springframework.data.mongodb.core.mapping.Field("guest_count")
    private Integer guestCount;

    private Long roomId;
    private Date checkInDate;
    private Date checkOutDate;
    private Long userId;
    private Boolean isPaid;
    private Double surcharge;

    @org.springframework.data.mongodb.core.mapping.Field("surcharge_note")
    private String surchargeNote;

    @org.springframework.data.mongodb.core.mapping.Field("deposit_rate")
    private Double depositRate;

    @org.springframework.data.mongodb.core.mapping.Field("deposit_base_amount")
    private Long depositBaseAmount;

    @org.springframework.data.mongodb.core.mapping.Field("deposit_required_amount")
    private Long depositRequiredAmount;

    @org.springframework.data.mongodb.core.mapping.Field("deposit_paid_amount")
    private Long depositPaidAmount;

    @org.springframework.data.mongodb.core.mapping.Field("deposit_paid_at")
    private Date depositPaidAt;

    @org.springframework.data.mongodb.core.mapping.Field("remaining_amount")
    private Long remainingAmount;

    @org.springframework.data.mongodb.core.mapping.Field("deposit_status")
    private String depositStatus;

    /** PENDING, DEPOSITED hoặc PAID; lưu riêng để giao diện nhận biết giai đoạn thanh toán. */
    @org.springframework.data.mongodb.core.mapping.Field("payment_stage")
    private String paymentStage;

    @org.springframework.data.mongodb.core.mapping.Field("points_to_redeem")
    private Integer pointsToRedeem;

    @org.springframework.data.mongodb.core.mapping.Field("loyalty_points_awarded")
    private Boolean loyaltyPointsAwarded;

    @org.springframework.data.mongodb.core.mapping.Field("earned_points")
    private Integer earnedPoints;

    @org.springframework.data.mongodb.core.mapping.Field("redeemed_points")
    private Integer redeemedPoints;

    @org.springframework.data.mongodb.core.mapping.Field("points_discount")
    private Double pointsDiscount;

    @org.springframework.data.mongodb.core.mapping.Field("loyalty_finalized")
    private Boolean loyaltyFinalized;

    @org.springframework.data.mongodb.core.mapping.Field("booking_confirmation_email_sent")
    private Boolean bookingConfirmationEmailSent;

    @org.springframework.data.mongodb.core.mapping.Field("payment_history")
    private List<PaymentTransaction> paymentHistory;

    @org.springframework.data.mongodb.core.mapping.Field("penalty_rate")
    private Double penaltyRate;

    @org.springframework.data.mongodb.core.mapping.Field("penalty_amount")
    private Double penaltyAmount;

    @org.springframework.data.mongodb.core.mapping.Field("refund_amount")
    private Double refundAmount;

    @org.springframework.data.mongodb.core.mapping.Field("cancellation_type")
    private String cancellationType;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PaymentTransaction {
        private String transactionId;
        private Date paymentDate;
        private Double amount;
        private String paymentMethod;
        private String bankCode;
        private String status;
        private String responseCode;
        private String note;
    }
}
