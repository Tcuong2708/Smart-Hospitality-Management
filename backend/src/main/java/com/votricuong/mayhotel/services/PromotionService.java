package com.votricuong.mayhotel.services;

import com.votricuong.mayhotel.documents.Promotion;
import com.votricuong.mayhotel.documents.Customer;
import com.votricuong.mayhotel.documents.CustomerPromotion;
import com.votricuong.mayhotel.repositories.PromotionRepository;
import com.votricuong.mayhotel.repositories.CustomerPromotionRepository;
import com.votricuong.mayhotel.repositories.CustomerRepository;
import com.votricuong.mayhotel.repositories.InvoiceRepository;
import com.votricuong.mayhotel.documents.Invoice;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.util.*;
import java.security.SecureRandom;
import java.util.stream.Collectors;

@Service
public class PromotionService {
    private final PromotionRepository promotionRepository;
    private final MongoTemplate mongoTemplate;
    private final SequenceGeneratorService sequenceGeneratorService;
    private final InvoiceRepository invoiceRepository;
    private final CustomerPromotionRepository customerPromotionRepository;
    private final CustomerRepository customerRepository;
    private final NotificationService notificationService;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final ZoneId HOTEL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    public PromotionService(PromotionRepository promotionRepository, MongoTemplate mongoTemplate,
                            SequenceGeneratorService sequenceGeneratorService,
                            InvoiceRepository invoiceRepository,
                            CustomerPromotionRepository customerPromotionRepository,
                            CustomerRepository customerRepository,
                            NotificationService notificationService) {
        this.promotionRepository = promotionRepository;
        this.mongoTemplate = mongoTemplate;
        this.sequenceGeneratorService = sequenceGeneratorService;
        this.invoiceRepository = invoiceRepository;
        this.customerPromotionRepository = customerPromotionRepository;
        this.customerRepository = customerRepository;
        this.notificationService = notificationService;
    }

    public List<Promotion> search(String query, String type, String status) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Date now = new Date();
        return promotionRepository.findAll().stream()
                // Trả trạng thái đúng ngay ở lần tải trang, không phải chờ lịch nền chạy.
                .peek(p -> p.setStatus(effectiveStatus(p, now)))
                .filter(p -> q.isEmpty()
                        || contains(p.getName(), q)
                        || contains(p.getCode(), q)
                        || contains(p.getDescription(), q))
                .filter(p -> type == null || type.isBlank() || type.equalsIgnoreCase(normalizedType(p)))
                .filter(p -> status == null || status.isBlank() || status.equalsIgnoreCase(effectiveStatus(p)))
                .sorted(Comparator.comparing(Promotion::getPriority,
                        Comparator.nullsFirst(Comparator.reverseOrder())))
                .toList();
    }

    /** Chương trình công khai đang hiệu lực, dùng cho banner và giá bán đại trà. */
    public List<Promotion> activePublicPromotions() {
        return search(null, null, "ACTIVE").stream()
                .filter(p -> p.getVisibility() == null || p.getVisibility().isBlank()
                        || "PUBLIC".equalsIgnoreCase(p.getVisibility()))
                .toList();
    }

    public List<CheckoutVoucherOption> availableVoucherOptionsForCheckout(
            double roomAmount, int roomCount, int guestCount, int nights,
            Date bookingDate, Date stayDate, Long roomTypeId, Long customerId) {
        List<Promotion> promotions = search(null, null, null);
        List<CustomerPromotion> assignments = customerId == null ? List.of()
                : customerPromotionRepository.findByCustomerId(customerId);
        List<Promotion> options = availableVoucherOptions(promotions, assignments);
        Set<Long> claimedIds = assignments.stream().map(CustomerPromotion::getPromotionId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> usablePrivateIds = assignments.stream()
                .filter(assignment -> "UNUSED".equalsIgnoreCase(assignment.getStatus()))
                .map(CustomerPromotion::getPromotionId).filter(Objects::nonNull).collect(Collectors.toSet());
        Quote automatic = bestQuote(promotions, roomAmount, roomCount, guestCount, nights,
                bookingDate, stayDate, roomTypeId, null, customerId, usablePrivateIds);

        return options.stream().map(promotion -> {
            Quote entered = bestQuote(promotions, roomAmount, roomCount, guestCount, nights,
                    bookingDate, stayDate, roomTypeId, promotion.getCode(), customerId, usablePrivateIds);
            boolean eligible = entered.promotion() != null
                    && Objects.equals(entered.promotion().getId(), promotion.getId());
            boolean selected = eligible && (automatic.promotion() == null
                    || entered.discount() >= automatic.discount());
            return new CheckoutVoucherOption(promotion, eligible, selected,
                    claimedIds.contains(promotion.getId()));
        }).toList();
    }

    private List<Promotion> availableVoucherOptions(List<Promotion> promotions,
                                                    List<CustomerPromotion> assignments) {
        Map<Long, Promotion> options = new LinkedHashMap<>();
        promotions.stream()
                .filter(promotion -> "ACTIVE".equalsIgnoreCase(effectiveStatus(promotion)))
                .filter(promotion -> promotion.getVisibility() == null || promotion.getVisibility().isBlank()
                        || "PUBLIC".equalsIgnoreCase(promotion.getVisibility()))
                .filter(this::hasUsableCode)
                .filter(promotion -> !isExhausted(promotion))
                .forEach(promotion -> options.put(promotion.getId(), promotion));

        if (!assignments.isEmpty()) {
            assignments.stream().filter(assignment -> "UNUSED".equalsIgnoreCase(assignment.getStatus()))
                    .forEach(assignment -> {
                Promotion promotion = assignment.getPromotionId() == null
                        ? null : promotions.stream()
                        .filter(item -> Objects.equals(item.getId(), assignment.getPromotionId()))
                        .findFirst().orElse(null);
                if (promotion == null && assignment.getPromotionCode() != null
                        && !assignment.getPromotionCode().isBlank()) {
                    promotion = promotionRepository.findByCodeIgnoreCase(assignment.getPromotionCode().trim())
                            .orElse(null);
                }
                if (promotion != null && "PRIVATE".equalsIgnoreCase(promotion.getVisibility())
                        && "ACTIVE".equalsIgnoreCase(effectiveStatus(promotion))
                        && hasUsableCode(promotion) && !isExhausted(promotion)) {
                    options.putIfAbsent(promotion.getId(), promotion);
                }
                    });
        }
        return List.copyOf(options.values());
    }

    public synchronized boolean claimPublicVoucher(Long promotionId, Long customerId) {
        if (customerId == null) {
            throw new IllegalArgumentException("Đăng nhập để nhận mã ưu đãi.");
        }
        Promotion promotion = promotionRepository.findById(promotionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy mã ưu đãi."));
        if (promotion.getVisibility() != null && !promotion.getVisibility().isBlank()
                && !"PUBLIC".equalsIgnoreCase(promotion.getVisibility())) {
            throw new IllegalArgumentException("Mã này không phải ưu đãi công khai để nhận.");
        }
        if (!"ACTIVE".equalsIgnoreCase(effectiveStatus(promotion))
                || !hasUsableCode(promotion) || isExhausted(promotion)) {
            throw new IllegalArgumentException("Mã ưu đãi đã hết hạn hoặc không còn khả dụng.");
        }
        if (customerPromotionRepository.existsByPromotionIdAndCustomerId(promotionId, customerId)) {
            return false;
        }

        customerPromotionRepository.save(CustomerPromotion.builder()
                .id(sequenceGeneratorService.generateSequence("gift_voucher_sequence"))
                .customerId(customerId)
                .promotionId(promotionId)
                .promotionCode(promotion.getCode())
                .status("UNUSED")
                .assignedAt(new Date())
                .build());
        promotion.setAssignedCount((int) customerPromotionRepository.countByPromotionId(promotionId));
        promotionRepository.save(promotion);
        return true;
    }

    public record CheckoutVoucherOption(Promotion promotion, boolean eligible,
                                       boolean selected, boolean claimed) {}

    private boolean hasUsableCode(Promotion promotion) {
        return promotion.getId() != null && promotion.getCode() != null && !promotion.getCode().isBlank();
    }

    private boolean isExhausted(Promotion promotion) {
        return promotion.getMaxUses() != null
                && number(promotion.getUsedCount(), 0) >= promotion.getMaxUses();
    }

    public Promotion save(Promotion promotion) {
        Promotion persisted = promotion.getId() == null
                ? null
                : promotionRepository.findById(promotion.getId()).orElse(null);
        if (promotion.getName() != null) {
            promotion.setName(promotion.getName().trim());
        }
        if (promotion.getCode() == null || promotion.getCode().isBlank()) {
            promotion.setCode(generateUniqueCode());
        } else {
            promotion.setCode(promotion.getCode().trim().toUpperCase(Locale.ROOT));
        }
        validate(promotion);
        boolean nameChanged = persisted == null || persisted.getName() == null
                || !persisted.getName().equalsIgnoreCase(promotion.getName());
        boolean duplicateName = nameChanged && (promotion.getId() == null
                ? promotionRepository.existsByNameIgnoreCase(promotion.getName())
                : promotionRepository.existsByNameIgnoreCaseAndIdNot(promotion.getName(), promotion.getId()));
        if (duplicateName) {
            throw new IllegalArgumentException("Tên chương trình khuyến mãi đã tồn tại.");
        }
        if (promotion.getCode() != null && !promotion.getCode().isBlank()) {
            boolean codeChanged = persisted == null || persisted.getCode() == null
                    || !persisted.getCode().equalsIgnoreCase(promotion.getCode());
            boolean duplicateCode = codeChanged && (promotion.getId() == null
                    ? promotionRepository.existsByCodeIgnoreCase(promotion.getCode())
                    : promotionRepository.existsByCodeIgnoreCaseAndIdNot(promotion.getCode(), promotion.getId()));
            if (duplicateCode) {
                throw new IllegalArgumentException("Mã khuyến mãi đã tồn tại.");
            }
        }
        if (promotion.getId() == null) {
            promotion.setId(sequenceGeneratorService.generateSequence("promotions_sequence"));
            promotion.setCreatedAt(new Date());
        } else if (promotion.getCreatedAt() == null) {
            promotionRepository.findById(promotion.getId())
                    .map(Promotion::getCreatedAt)
                    .ifPresentOrElse(
                            promotion::setCreatedAt,
                            () -> promotion.setCreatedAt(new Date()));
        }
        if (promotion.getUsedCount() == null) promotion.setUsedCount(0);
        if (promotion.getPriority() == null) promotion.setPriority(0);
        if (promotion.getStatus() == null || promotion.getStatus().isBlank()) {
            promotion.setStatus("DRAFT");
        }
        if (promotion.getCombinable() == null) promotion.setCombinable(false);
        if ("VOUCHER".equalsIgnoreCase(normalizedType(promotion))
                && promotion.getMaxUsesPerCustomer() == null) {
            promotion.setMaxUsesPerCustomer(1);
        }
        if (promotion.getVisibility() == null || promotion.getVisibility().isBlank()) {
            promotion.setVisibility("PUBLIC");
        } else {
            promotion.setVisibility(promotion.getVisibility().trim().toUpperCase(Locale.ROOT));
        }
        if (promotion.getAssignedCount() == null) promotion.setAssignedCount(0);
        promotion.setStatus(effectiveStatus(promotion));
        return promotionRepository.save(promotion);
    }

    private String generateUniqueCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder suffix = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                suffix.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
            }
            String code = "MAY" + suffix;
            if (!promotionRepository.existsByCodeIgnoreCase(code)) {
                return code;
            }
        }
        throw new IllegalStateException("Không thể sinh mã khuyến mãi duy nhất. Vui lòng thử lại.");
    }

    public void disable(Long id) {
        Promotion promotion = promotionRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khuyến mãi."));
        promotion.setStatus("DISABLED");
        promotionRepository.save(promotion);
    }

    /** Xóa cứng chương trình và các phiếu quà tặng đã phát hành từ chương trình đó. */
    public void deleteHard(Long id) {
        Promotion promotion = promotionRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khuyến mãi."));
        customerPromotionRepository.deleteByPromotionId(id);
        promotionRepository.delete(promotion);
    }

    public Optional<Promotion> findByCode(String code) {
        if (code == null || code.isBlank()) return Optional.empty();
        return promotionRepository.findByCodeIgnoreCase(code.trim());
    }

    public Optional<Promotion> findById(Long id) {
        return id == null ? Optional.empty() : promotionRepository.findById(id);
    }

    public synchronized SendResult sendToCustomers(Long promotionId, List<Long> customerIds) {
        Promotion promotion = promotionRepository.findById(promotionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khuyến mãi."));
        if (!"PRIVATE".equalsIgnoreCase(promotion.getVisibility())) {
            throw new IllegalArgumentException("Chỉ khuyến mãi riêng tư mới có thể gửi cho khách hàng.");
        }
        if (promotion.getCode() == null || promotion.getCode().isBlank()) {
            throw new IllegalArgumentException("Khuyến mãi riêng tư phải có mã.");
        }
        int sent = 0;
        int alreadySent = 0;
        for (Long customerId : new LinkedHashSet<>(customerIds)) {
            if (customerId == null) continue;
            Customer customer = customerRepository.findById(customerId).orElse(null);
            if (customer == null) continue;
            if (customerPromotionRepository.existsByPromotionIdAndCustomerId(promotionId, customerId)) {
                alreadySent++;
                continue;
            }
            customerPromotionRepository.save(CustomerPromotion.builder()
                    .id(sequenceGeneratorService.generateSequence("gift_voucher_sequence"))
                    .customerId(customerId).promotionId(promotionId).promotionCode(promotion.getCode())
                    .status("UNUSED").assignedAt(new Date()).build());
            notificationService.create(customerId, customer.getUserId(), "PROMOTION_GIFTED",
                    "Bạn nhận được ưu đãi mới",
                    "Mã " + promotion.getCode() + " — " + promotion.getName()
                            + ". Mã chỉ áp dụng 1 lần cho 1 lần đặt phòng và không thể dùng lại sau khi đặt phòng thành công."
                            + " Hạn dùng đến " + formatDate(promotion.getEndDate()) + ".",
                    "bi-gift-fill", "/customer/vouchers");
            sent++;
        }
        promotion.setAssignedCount((int) customerPromotionRepository.countByPromotionId(promotionId));
        promotionRepository.save(promotion);
        return new SendResult(sent, alreadySent);
    }

    public Set<Long> getAssignedCustomerIds(Long promotionId) {
        return customerPromotionRepository.findByPromotionId(promotionId).stream()
                .map(CustomerPromotion::getCustomerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    public record SendResult(int sent, int alreadySent) {}

    public boolean canCustomerUse(Long promotionId, Long customerId) {
        return promotionId != null && customerId != null
                && customerPromotionRepository.existsByPromotionIdAndCustomerIdAndStatus(
                        promotionId, customerId, "UNUSED");
    }

    public void markPrivatePromotionUsed(Long promotionId, Long customerId,
                                         Long bookingId, Long invoiceId) {
        if (promotionId == null || customerId == null) return;
        promotionRepository.findById(promotionId)
                .filter(item -> "PRIVATE".equalsIgnoreCase(item.getVisibility()))
                .ifPresent(item -> customerPromotionRepository
                        .findByPromotionIdAndCustomerId(promotionId, customerId)
                        .filter(link -> "UNUSED".equalsIgnoreCase(link.getStatus()))
                        .ifPresent(link -> {
                            link.setStatus("USED");
                            link.setUsedAt(new Date());
                            link.setUsedBookingId(bookingId);
                            link.setUsedInvoiceId(invoiceId);
                            customerPromotionRepository.save(link);
                        }));
    }

    public Quote bestQuote(double roomAmount, int roomCount, int guestCount, int nights,
                           Date bookingDate, Date stayDate, Long roomTypeId, String voucherCode) {
        return bestQuote(roomAmount, roomCount, guestCount, nights, bookingDate, stayDate,
                roomTypeId, voucherCode, null);
    }

    public Quote bestQuote(double roomAmount, int roomCount, int guestCount, int nights,
                           Date bookingDate, Date stayDate, Long roomTypeId, String voucherCode,
                           Long customerId) {
        return bestQuote(search(null, null, null), roomAmount, roomCount, guestCount, nights,
                bookingDate, stayDate, roomTypeId, voucherCode, customerId);
    }

    public CheckoutQuote quoteForCheckout(double roomAmount, int roomCount, int guestCount, int nights,
                                          Date bookingDate, Date stayDate, Long roomTypeId,
                                          String voucherCode, Long customerId) {
        List<Promotion> candidates = search(null, null, null);
        Quote automatic = bestQuote(candidates, roomAmount, roomCount, guestCount, nights,
                bookingDate, stayDate, roomTypeId, null, customerId);
        if (voucherCode == null || voucherCode.isBlank()) {
            return new CheckoutQuote(automatic, null);
        }

        Quote entered = bestQuote(candidates, roomAmount, roomCount, guestCount, nights,
                bookingDate, stayDate, roomTypeId, voucherCode, customerId);
        if (entered.promotion() == null) {
            return new CheckoutQuote(automatic, null);
        }
        Quote selected = automatic.promotion() == null || entered.discount() >= automatic.discount()
                ? entered : automatic;
        return new CheckoutQuote(selected, entered);
    }

    private Quote bestQuote(List<Promotion> promotions, double roomAmount, int roomCount, int guestCount,
                            int nights, Date bookingDate, Date stayDate, Long roomTypeId,
                            String voucherCode, Long customerId) {
        return bestQuote(promotions, roomAmount, roomCount, guestCount, nights, bookingDate, stayDate,
                roomTypeId, voucherCode, customerId, null);
    }

    private Quote bestQuote(List<Promotion> promotions, double roomAmount, int roomCount, int guestCount,
                            int nights, Date bookingDate, Date stayDate, Long roomTypeId,
                            String voucherCode, Long customerId, Set<Long> usablePrivatePromotionIds) {
        List<Promotion> candidates = promotions.stream()
                .filter(p -> isEligible(p, roomAmount, roomCount, guestCount, nights,
                        bookingDate, stayDate, roomTypeId, voucherCode, customerId,
                        usablePrivatePromotionIds))
                .toList();
        return candidates.stream()
                .map(p -> new Quote(p, calculateDiscount(p, roomAmount, roomCount, nights),
                        effectiveStatus(p)))
                .max(Comparator.comparing(Quote::discount)
                        .thenComparing(q -> q.promotion().getPriority(),
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElse(new Quote(null, 0, "NONE"));
    }

    public record CheckoutQuote(Quote selected, Quote enteredVoucher) {
        public boolean voucherValid() {
            return enteredVoucher != null && enteredVoucher.promotion() != null;
        }
    }

    public boolean reserveVoucher(Promotion promotion, Invoice invoice) {
        if (promotion == null || !"VOUCHER".equalsIgnoreCase(normalizedType(promotion))) return true;
        if (invoice != null && promotion.getMaxUsesPerCustomer() != null) {
            long usedByCustomer = 0;
            if (invoice.getUserId() != null) {
                usedByCustomer = invoiceRepository.findByPromoIdAndUserId(promotion.getId(), invoice.getUserId())
                        .stream().filter(this::isPaidInvoice).count();
            } else if (invoice.getPhone() != null && !invoice.getPhone().isBlank()) {
                usedByCustomer = invoiceRepository.findByPromoIdAndPhone(promotion.getId(), invoice.getPhone())
                        .stream().filter(this::isPaidInvoice).count();
            }
            if (usedByCustomer >= promotion.getMaxUsesPerCustomer()) return false;
        }
        Query query = Query.query(Criteria.where("_id").is(promotion.getId())
                .and("status").nin("DISABLED", "EXPIRED")
                .and("usedCount").lt(promotion.getMaxUses() == null ? Integer.MAX_VALUE : promotion.getMaxUses()));
        Update update = new Update().inc("usedCount", 1);
        return mongoTemplate.findAndModify(query, update, Promotion.class) != null;
    }

    private boolean isPaidInvoice(Invoice invoice) {
        return Boolean.TRUE.equals(invoice.getIsPaid())
                && !"CANCELLED".equalsIgnoreCase(invoice.getInvoiceStatus())
                && !"CANCELED".equalsIgnoreCase(invoice.getInvoiceStatus());
    }

    public void releaseVoucher(Promotion promotion) {
        if (promotion != null && "VOUCHER".equalsIgnoreCase(normalizedType(promotion))) {
            mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(promotion.getId())
                            .and("usedCount").gt(0)),
                    new Update().inc("usedCount", -1), Promotion.class);
        }
    }

    @Scheduled(cron = "0 * * * * *", zone = "Asia/Ho_Chi_Minh")
    public void refreshStatuses() {
        Date now = new Date();
        for (Promotion promotion : promotionRepository.findAll()) {
            String next = effectiveStatus(promotion, now);
            if (!next.equals(promotion.getStatus())
                    && !"DISABLED".equalsIgnoreCase(promotion.getStatus())) {
                promotion.setStatus(next);
                promotionRepository.save(promotion);
            }
        }
    }

    private boolean isEligible(Promotion p, double roomAmount, int roomCount, int guests, int nights,
                               Date bookingDate, Date stayDate, Long roomTypeId, String voucherCode,
                               Long customerId, Set<Long> usablePrivatePromotionIds) {
        if (!"ACTIVE".equalsIgnoreCase(effectiveStatus(p))
                || (p.getMaxUses() != null && number(p.getUsedCount(), 0) >= p.getMaxUses())
                || (p.getMinimumOrderAmount() != null && roomAmount < p.getMinimumOrderAmount())
                || (p.getMinimumRooms() != null && roomCount < p.getMinimumRooms())
                || (p.getMinimumGuests() != null && guests < p.getMinimumGuests())
                || (p.getMinimumNights() != null && nights < p.getMinimumNights())
                || (p.getEligibleRoomTypeIds() != null && !p.getEligibleRoomTypeIds().isEmpty()
                    && !p.getEligibleRoomTypeIds().contains(roomTypeId))
                || !inDateRange(p, Boolean.TRUE.equals(p.getApplyOnBookingDate()) ? bookingDate : stayDate)) {
            return false;
        }
        if (voucherCode != null && !voucherCode.isBlank()) {
            if (p.getCode() == null || !voucherCode.trim().equalsIgnoreCase(p.getCode().trim())) {
                return false;
            }
            if ("PRIVATE".equalsIgnoreCase(p.getVisibility())
                    && !(usablePrivatePromotionIds == null
                        ? canCustomerUse(p.getId(), customerId)
                        : usablePrivatePromotionIds.contains(p.getId()))) {
                return false;
            }
        } else if ("VOUCHER".equalsIgnoreCase(normalizedType(p))) {
            return false;
        } else if ("PRIVATE".equalsIgnoreCase(p.getVisibility())) {
            return false;
        }
        if (p.getAdvanceDays() != null && bookingDate != null && stayDate != null
                && (stayDate.getTime() - bookingDate.getTime()) / 86400000L < p.getAdvanceDays()) {
            return false;
        }
        if (p.getEligibleWeekdays() != null && stayDate != null) {
            int day = Instant.ofEpochMilli(stayDate.getTime()).atZone(ZoneId.systemDefault())
                    .getDayOfWeek().getValue();
            if (!p.getEligibleWeekdays().contains(day)) return false;
        }
        return true;
    }

    private double calculateDiscount(Promotion p, double base, int rooms, int nights) {
        if (p.getTiers() != null && !p.getTiers().isEmpty()) {
            return p.getTiers().stream()
                    .filter(t -> number(t.get("min"), 0) <= (p.getType() != null && p.getType().equals("GROUP") ? rooms : nights))
                    .mapToDouble(t -> discount(base, String.valueOf(t.getOrDefault("discountType", "PERCENT")),
                            number(t.get("value"), 0)))
                    .max().orElse(0);
        }
        return discount(base, p.getDiscountType(), p.getDiscountType() != null
                && p.getDiscountType().equalsIgnoreCase("AMOUNT")
                ? p.getDiscountAmount() : p.getDiscountPercent());
    }

    private double discount(double base, String type, Double value) {
        if (value == null || value <= 0) return 0;
        double result = "AMOUNT".equalsIgnoreCase(type) ? value : base * value / 100.0;
        return Math.max(0, Math.min(base, result));
    }

    private boolean inDateRange(Promotion p, Date date) {
        if (date == null) return true;
        java.time.LocalDate target = toLocalDate(date);
        java.time.LocalDate start = p.getStartDate() == null ? null : toLocalDate(p.getStartDate());
        java.time.LocalDate end = p.getEndDate() == null ? null : toLocalDate(p.getEndDate());
        return (start == null || !target.isBefore(start))
                && (end == null || !target.isAfter(end));
    }

    private String effectiveStatus(Promotion p) {
        return effectiveStatus(p, new Date());
    }

    private String effectiveStatus(Promotion p, Date now) {
        // Tạm ngưng và bản nháp là quyết định thủ công, lịch không tự kích hoạt lại.
        if (p.getStatus() != null && "DISABLED".equalsIgnoreCase(p.getStatus())) return "DISABLED";
        if (p.getStatus() != null && "DRAFT".equalsIgnoreCase(p.getStatus())) return "DRAFT";
        java.time.LocalDate today = toLocalDate(now);
        if (p.getStartDate() != null && today.isBefore(toLocalDate(p.getStartDate()))) return "SCHEDULED";
        if (p.getEndDate() != null && today.isAfter(toLocalDate(p.getEndDate()))) return "EXPIRED";
        // Trong khoảng ngày áp dụng, trạng thái lịch luôn là đang diễn ra, kể cả trước đó
        // bản ghi đã mang SCHEDULED hoặc EXPIRED vì quản lý vừa sửa lại thời gian.
        return "ACTIVE";
    }

    private java.time.LocalDate toLocalDate(Date date) {
        return date.toInstant().atZone(HOTEL_ZONE).toLocalDate();
    }

    private String normalizedType(Promotion p) {
        return p.getType() == null || p.getType().isBlank() ? "SPECIAL_DATE" : p.getType();
    }

    private boolean contains(String value, String q) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(q);
    }

    private double number(Object value, double fallback) {
        return value instanceof Number n ? n.doubleValue() : fallback;
    }

    private String formatDate(Date date) {
        if (date == null) return "không giới hạn";
        return java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")
                .format(date.toInstant().atZone(HOTEL_ZONE).toLocalDate());
    }

    private void validate(Promotion p) {
        if (p.getName() == null || p.getName().isBlank()) throw new IllegalArgumentException("Tên không được để trống.");
        if (p.getStartDate() != null && p.getEndDate() != null && p.getEndDate().before(p.getStartDate())) {
            throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu.");
        }
        if (p.getDiscountPercent() != null && (p.getDiscountPercent() < 0 || p.getDiscountPercent() > 100)) {
            throw new IllegalArgumentException("Phần trăm giảm phải từ 0 đến 100.");
        }
        if ("VOUCHER".equalsIgnoreCase(normalizedType(p))
                && (p.getCode() == null || p.getCode().isBlank())) {
            throw new IllegalArgumentException("Voucher phải có mã.");
        }
    }

    public record Quote(Promotion promotion, double discount, String status) {}
}
