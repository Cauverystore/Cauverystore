package com.cauverystore.service;

import com.cauverystore.config.JwtUtil;
import com.cauverystore.dto.AdminDashboardResponse;
import com.cauverystore.dto.InvoiceResponse;
import com.cauverystore.dto.OrderTimelineResponse;
import com.cauverystore.entities.*;
import com.cauverystore.exception.InvalidOrderStatusException;
import com.cauverystore.exception.OrderNotFoundException;
import com.cauverystore.exception.UserNotFoundException;
import com.cauverystore.repository.*;
import com.cauverystore.util.GstComplianceUtil;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private StockMovementService stockMovements;

    /** Selling unregistered inside Tamil Nadu; null only in unit tests (then never active). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private NoGstModeService noGstMode;

    /** Tells the courier side about a cancellation once it is saved; null only in unit tests. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    org.springframework.context.ApplicationEventPublisher events;

    private void announceCancelled(Order order) {
        if (events != null && order.getShiprocketOrderId() != null) {
            events.publishEvent(new OrderCancelledEvent(order.getId(), order.getShiprocketOrderId(), order.getTrackingNumber()));
        }
    }

    /** Gift wrap price, GST inside. Checkout shows the same figure. */
    public static final double GIFT_WRAP_CHARGE = 49.0;

    private DeliveryChargeService deliveryCharges = DeliveryChargeService.defaults();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setDeliveryCharges(DeliveryChargeService deliveryCharges) {
        if (deliveryCharges != null) this.deliveryCharges = deliveryCharges;
    }

    private final OrderRepository orderRepo;
    private final OrderItemRepository orderItemRepo;
    private final CartRepository cartRepo;
    private final ProductRepository productRepo;
    private final UserRepository userRepo;
    private final InventoryRepository inventoryRepo;
    private final CartService cartService;
    private final InventoryService inventoryService;
    private final NotificationService notificationService;
    private final RefundRepository refundRepo;
    private final AddressRepository addressRepo;
    private final JwtUtil jwtUtil;
    private final InvoicePdfService invoicePdfService;
    private final AuditService auditService;
    private final GstInvoiceService gstInvoiceService;
    private final GstConfigurationRepository gstConfigRepo;
    private final SellerRegistrationRepository sellerRegRepo;
    private final ProductService productService;
    private final CouponService couponService;
    private final ReturnRequestRepository returnRequestRepo;
    private final AccountRestrictionService accountRestrictionService;
    private final ReturnEligibilityService returnEligibilityService;
    private final PaymentService paymentService;
    private final PaymentRepository paymentRepo;
    private final CreditNoteService creditNoteService;
    private final CourierTrackingService courierTrackingService;
    private final GstRateResolver gstRateResolver;

    public OrderService(OrderRepository orderRepo, OrderItemRepository orderItemRepo,
                        CartRepository cartRepo, ProductRepository productRepo,
                        UserRepository userRepo, InventoryRepository inventoryRepo,
                        CartService cartService, InventoryService inventoryService,
                        NotificationService notificationService, RefundRepository refundRepo,
                        AddressRepository addressRepo, JwtUtil jwtUtil,
                        InvoicePdfService invoicePdfService,
                        AuditService auditService,
                        GstInvoiceService gstInvoiceService,
                        GstConfigurationRepository gstConfigRepo,
                        SellerRegistrationRepository sellerRegRepo,
                        ProductService productService,
                        CouponService couponService,
                        ReturnRequestRepository returnRequestRepo,
                        PaymentService paymentService,
                        PaymentRepository paymentRepo,
                        CreditNoteService creditNoteService,
                        CourierTrackingService courierTrackingService,
                        GstRateResolver gstRateResolver,
                        AccountRestrictionService accountRestrictionService,
                        ReturnEligibilityService returnEligibilityService) {
        this.accountRestrictionService = accountRestrictionService;
        this.returnEligibilityService = returnEligibilityService;
        this.orderRepo = orderRepo;
        this.orderItemRepo = orderItemRepo;
        this.cartRepo = cartRepo;
        this.productRepo = productRepo;
        this.userRepo = userRepo;
        this.inventoryRepo = inventoryRepo;
        this.cartService = cartService;
        this.inventoryService = inventoryService;
        this.notificationService = notificationService;
        this.refundRepo = refundRepo;
        this.addressRepo = addressRepo;
        this.jwtUtil = jwtUtil;
        this.invoicePdfService = invoicePdfService;
        this.auditService = auditService;
        this.gstInvoiceService = gstInvoiceService;
        this.gstConfigRepo = gstConfigRepo;
        this.sellerRegRepo = sellerRegRepo;
        this.productService = productService;
        this.couponService = couponService;
        this.returnRequestRepo = returnRequestRepo;
        this.paymentService = paymentService;
        this.paymentRepo = paymentRepo;
        this.creditNoteService = creditNoteService;
        this.courierTrackingService = courierTrackingService;
        this.gstRateResolver = gstRateResolver;
    }

    /**
     * GST inside the basket, resolved per line item from its HSN code via the CBIC rate master.
     *
     * Prices are GST-inclusive - the price a customer sees is what they pay - so the tax is
     * taken out of each line rather than added to it. Any order-level discount is apportioned
     * across items in proportion to their value, and each line is taxed on what is actually
     * paid for it. That includes the rate itself: the ₹2,500 clothing band is tested on the
     * per-piece price after the coupon, so a ₹2,600 shirt sold for ₹2,400 is taxed as a
     * ₹2,400 shirt.
     *
     * Delivery charged by the seller is part of the same supply as the goods (a composite
     * supply, section 8(a)), so the tax inside it is at the goods' rate - the highest rate in
     * the basket where items differ, which can never under-declare.
     *
     * Returns the total only. The CGST/SGST vs IGST split is applied on the invoice, which
     * knows the place of supply; both sum to the same rate, so the amount is correct either way.
     */
    /**
     * GST on an old order that predates both stored tax and GST-inclusive prices: its prices
     * were before tax, so the tax was added on top, and a reprint must say what was charged.
     */
    private double legacyGstOnItems(List<OrderItem> items, LocalDate supplyDate) {
        double tax = 0.0;
        for (OrderItem item : items == null ? List.<OrderItem>of() : items) {
            double lineValue = item.getPrice() * item.getQuantity();
            GstRateResolver.Resolved resolved = gstRateResolver.resolve(
                    item.getProduct(), false, supplyDate, item.getPrice());
            tax += Math.round(lineValue * resolved.getTotalRate() / 100.0 * 100.0) / 100.0;
            tax += resolved.cessOn(lineValue);
        }
        return Math.round(tax * 100.0) / 100.0;
    }

    private double computeGstOnItems(List<OrderItem> items, double subTotal, double discount,
                                     double deliveryCharge, double giftWrapCharge) {
        return computeGstOnItems(items, subTotal, discount, deliveryCharge, giftWrapCharge, LocalDate.now());
    }

    /**
     * @param supplyDate the date whose rates apply. Today for a new order; the order's own date
     *                   when re-deriving tax for an old one, so a reprint cannot silently
     *                   restate history at rates that came in afterwards.
     */
    private double computeGstOnItems(List<OrderItem> items, double subTotal, double discount,
                                     double deliveryCharge, double giftWrapCharge, LocalDate supplyDate) {
        if (items == null || items.isEmpty()) return 0.0;
        double retainedFactor = subTotal > 0 ? Math.max(subTotal - discount, 0) / subTotal : 0.0;

        double tax = 0.0;
        GstRateResolver.Resolved principal = null;
        for (OrderItem item : items) {
            double paidPerPiece = item.getPrice() * retainedFactor;
            double linePaid = Math.round(item.getPrice() * item.getQuantity() * retainedFactor * 100.0) / 100.0;
            // Per-piece price after discount: apparel/footwear bands are "per piece"/"per pair"
            // and turn on what is actually paid.
            GstRateResolver.Resolved resolved = gstRateResolver.resolve(
                    item.getProduct(), false, supplyDate, paidPerPiece);
            // Cess is a charge on the goods like GST and sits inside the price the same way.
            tax += resolved.splitInclusive(linePaid).allTax();
            if (principal == null || resolved.getTotalRate() > principal.getTotalRate()) {
                principal = resolved;
            }
        }
        if (deliveryCharge > 0 && principal != null) {
            tax += principal.splitInclusive(deliveryCharge).allTax();
        }
        // Gift wrapping the seller's own goods is part of the same supply too, taxed the same
        // way. Split on its own, as the invoice shows it as its own line.
        if (giftWrapCharge > 0 && principal != null) {
            tax += principal.splitInclusive(giftWrapCharge).allTax();
        }
        return Math.round(tax * 100.0) / 100.0;
    }

    private User extractUserFromHeader(String authHeader) {
        String token = authHeader.startsWith("Bearer ") ? authHeader.substring(7) : authHeader;
        String email = jwtUtil.getEmailFromToken(token);
        User user = userRepo.findByEmail(email);
        if (user == null) throw new RuntimeException("User not found");
        return user;
    }

    private String primaryLine(Address a) {
        return a.getLine1() != null && !a.getLine1().isBlank() ? a.getLine1() : a.getStreet();
    }

    private String formatAddress(Address a) {
        List<String> parts = new ArrayList<>();
        if (a.getLine1() != null && !a.getLine1().isBlank()) parts.add(a.getLine1());
        else if (a.getStreet() != null) parts.add(a.getStreet());
        if (a.getLine2() != null && !a.getLine2().isBlank()) parts.add(a.getLine2());
        if (a.getCity() != null) parts.add(a.getCity());
        if (a.getState() != null) parts.add(a.getState());
        if (a.getPincode() != null) parts.add(a.getPincode());
        if (a.getCountry() != null && !"India".equalsIgnoreCase(a.getCountry().trim())) parts.add(a.getCountry());
        return String.join(", ", parts);
    }

    /**
     * Attaches an address to the order without minting a duplicate row. If the incoming address
     * already exists in the database (chosen from the address book at checkout) it is returned
     * as-is; otherwise the user's active addresses are searched on the dedupe key
     * (user + line1-or-street + pincode) and a match is reused instead of saved again.
     */
    private Address resolveOrCreateAddress(User user, Address incoming) {
        incoming.setUser(user);
        if (incoming.getId() != null) {
            return incoming;
        }
        String line = primaryLine(incoming);
        String pincode = incoming.getPincode();
        if (line != null && pincode != null) {
            Address existing = addressRepo.findActiveByUser(user).stream()
                    .filter(a -> pincode.equalsIgnoreCase(a.getPincode()))
                    .filter(a -> line.equalsIgnoreCase(primaryLine(a)))
                    .findFirst()
                    .orElse(null);
            if (existing != null) {
                return existing;
            }
        }
        if (incoming.getActiveFlag() == null) {
            incoming.setActiveFlag(true);
        }
        if (incoming.getCountry() == null || incoming.getCountry().isBlank()) {
            incoming.setCountry("India");
        }
        if (incoming.getLine1() == null || incoming.getLine1().isBlank()) {
            incoming.setLine1(incoming.getStreet());
        }
        if (incoming.getStreet() == null || incoming.getStreet().isBlank()) {
            incoming.setStreet(incoming.getLine1());
        }
        return addressRepo.save(incoming);
    }

    public Order placeOrder(String username, Address address, String paymentMethod) {
        return placeOrder(username, address, paymentMethod, null);
    }

    public Order placeOrder(String username, Address address, String paymentMethod, String promoCode) {
        return placeOrder(username, address, paymentMethod, promoCode, false);
    }

    public Order placeOrder(String username, Address address, String paymentMethod, String promoCode,
                            boolean giftWrap) {
        User user = userRepo.findByUsername(username);
        if (user == null) {
            throw new UserNotFoundException("User not found: " + username);
        }
        // A suspended account may see out the orders it already has, but may not start another.
        accountRestrictionService.requireMayPlaceOrder(user);

        // While the store sells without GST it may deliver only inside Tamil Nadu. Checked
        // before anything is saved or any stock is taken.
        if (noGstMode != null) noGstMode.requireDeliverable(address);

        Address savedAddress = resolveOrCreateAddress(user, address);

        Cart cart = cartService.getCart(user);
        List<CartItem> activeItems = cart.getItems().stream()
                .filter(item -> !item.isSavedForLater())
                .collect(Collectors.toList());

        if (activeItems.isEmpty()) {
            throw new RuntimeException("Cart has no active items");
        }

        for (CartItem cartItem : activeItems) {
            Product product = cartItem.getProduct();
            int qty = cartItem.getQuantity();

            // It may have been withdrawn after it went into the cart.
            if (!ProductService.isAvailableToShoppers(product)) {
                throw new RuntimeException(product.getName()
                        + " is no longer available. Please remove it from your cart.");
            }

            // A product sold in sizes cannot be ordered without one, and the chosen size must
            // itself have enough stock - the product total alone would let the last M be sold twice.
            com.cauverystore.entities.ProductVariant chosen = cartItem.getVariant();
            boolean hasVariants = product.getVariants() != null && !product.getVariants().isEmpty();
            if (hasVariants && chosen == null) {
                throw new RuntimeException("Please choose an option (such as a size) for " + product.getName());
            }
            if (chosen != null && (chosen.getStock() == null || chosen.getStock() < qty)) {
                throw new RuntimeException("Insufficient stock for " + product.getName()
                        + " (" + chosen.getVariantValue() + ")");
            }

            Inventory inventory = inventoryRepo.findByProduct_Id(product.getId());
            if (inventory != null) {
                if (inventory.getStock() < qty) {
                    throw new RuntimeException("Insufficient stock for " + product.getName());
                }
            } else {
                if (product.getStock() == null || product.getStock() < qty) {
                    throw new RuntimeException("Insufficient stock for " + product.getName());
                }
            }
        }

        Order order = new Order();
        order.setUser(user);
        order.setAddress(savedAddress);
        order.setStatus("PLACED");
        order.setPaymentMethod(paymentMethod != null ? paymentMethod : "COD");

        double subTotal = 0;
        List<OrderItem> orderItems = new ArrayList<>();
        List<Long> stockMovementIds = new ArrayList<>();

        for (CartItem cartItem : activeItems) {
            Product product = cartItem.getProduct();
            int qty = cartItem.getQuantity();
            // A variant's own price overrides the base product price when set; otherwise charge
            // whatever active discount currently applies. This must match what the cart/checkout
            // UI actually showed the customer, or the charged amount silently diverges from it.
            double price = (cartItem.getVariant() != null && cartItem.getVariant().getPrice() != null)
                    ? cartItem.getVariant().getPrice()
                    : productService.getDiscountedPriceDouble(product.getId());

            OrderItem orderItem = new OrderItem();
            orderItem.setOrder(order);
            orderItem.setProduct(product);
            orderItem.setQuantity(qty);
            orderItem.setPrice(price);
            if (cartItem.getVariant() != null) {
                orderItem.setVariant(cartItem.getVariant());
            }
            orderItems.add(orderItem);
            subTotal += price * qty;

            stockMovementIds.add(inventoryService.deductStock(product, cartItem.getVariant(), qty));
        }

        // Never trust a client-computed discount for what actually gets charged - re-validate
        // the coupon against the server-computed subtotal and recompute the discount here.
        com.cauverystore.entities.Coupon appliedCoupon = null;
        double discount = 0;
        if (promoCode != null && !promoCode.isBlank()) {
            appliedCoupon = couponService.validate(promoCode, subTotal);
            discount = couponService.computeDiscount(appliedCoupon, subTotal);
        }

        // By parcel weight, on top of the prices - the same rule the cart showed.
        double deliveryCharge = (appliedCoupon != null && appliedCoupon.isFreeShipping())
                ? 0 : deliveryCharges.chargeFor(activeItems, subTotal);
        double goodsAmount = Math.max(subTotal - discount, 0);
        // Prices include GST, so the customer pays the goods and delivery as shown; the tax is
        // the part of that which is GST, recorded for the invoice and returns.
        // Gift wrap is charged here, by the server, at the price checkout shows. It used to be
        // added to the total on screen only, so the order and the payment disagreed by it.
        double giftWrapCharge = giftWrap ? GIFT_WRAP_CHARGE : 0;
        // The store's own goods carry no GST while it is unregistered; only goods from a
        // registered seller have tax inside them, and delivery and gift wrap follow those goods.
        List<OrderItem> taxedItems = noGstMode == null ? orderItems : orderItems.stream()
                .filter(i -> !noGstMode.appliesTo(i.getProduct().getSellerId()))
                .collect(Collectors.toList());
        boolean noGst = taxedItems.size() < orderItems.size();
        double tax = taxedItems.isEmpty() ? 0.0
                : computeGstOnItems(taxedItems, subTotal, discount,
                        taxedItems.size() == orderItems.size() ? deliveryCharge : 0,
                        taxedItems.size() == orderItems.size() ? giftWrapCharge : 0);
        double totalAmount = goodsAmount + deliveryCharge + giftWrapCharge;

        order.setItems(orderItems);
        order.setSubTotal(subTotal);
        order.setTax(tax);
        order.setDeliveryCharge(deliveryCharge);
        order.setGiftWrapCharge(giftWrapCharge > 0 ? giftWrapCharge : null);
        order.setTotalAmount(totalAmount);
        order.setPricesIncludeTax(!noGst || tax > 0);
        if (noGst) order.setNoGst(true);

        if (appliedCoupon != null) {
            couponService.recordUsage(appliedCoupon);
        }

        OrderTimeline timeline = new OrderTimeline();
        timeline.setOrder(order);
        timeline.setStatus("PLACED");
        timeline.setMessage("Order placed successfully");
        timeline.setTimestamp(LocalDateTime.now());
        order.setTimeline(new ArrayList<>(List.of(timeline)));

        Order savedOrder = orderRepo.save(order);
        // Only a label on the history: the order is placed, so a failure here must not undo it.
        if (stockMovements != null) {
            try {
                stockMovements.linkToOrder(stockMovementIds, savedOrder.getId());
            } catch (Exception e) {
                log.warn("Could not label stock history for order {}: {}", savedOrder.getId(), e.getMessage());
            }
        }

        for (OrderItem item : orderItems) {
            item.setOrder(savedOrder);
            orderItemRepo.save(item);
        }

        cart.getItems().removeIf(item -> !item.isSavedForLater());
        cart.setTotalItems(0);
        cart.setTotalPrice(0.0);
        cartRepo.save(cart);

        // Set sellerId from first product's seller
        if (!activeItems.isEmpty()) {
            Long firstSellerId = activeItems.get(0).getProduct().getSellerId();
            if (firstSellerId != null) {
                savedOrder.setSellerId(firstSellerId);
                orderRepo.save(savedOrder);
            }
        }

        // GST invoice auto-generation is deferred to OrderController (after this order
        // transaction commits) so a best-effort failure can never roll back the order.

        auditService.log(user.getId(), user.getEmail(), "ORDER_PLACED",
                "Order", savedOrder.getId(),
                "Order #" + savedOrder.getId() + " placed for " + totalAmount, null);

        notificationService.sendOrderPlaced(savedOrder, discount);
        notificationService.createNotification(user.getId(), "ORDER", "Order Placed",
                "Your order #" + savedOrder.getId() + " has been placed successfully.");

        return savedOrder;
    }

    public List<Order> getOrders(String username) {
        User user = userRepo.findByUsername(username);
        if (user == null) {
            throw new UserNotFoundException("User not found: " + username);
        }
        return orderRepo.findByUser(user);
    }

    public List<OrderItem> getOrderItems(Long orderId, String authHeader) {
        User user = extractUserFromHeader(authHeader);
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        verifyOrderOwnership(order, user.getId());
        return orderItemRepo.findByOrder_Id(orderId);
    }

    public Map<String, Object> getOrderDetail(Long orderId, String authHeader) {
        User user = extractUserFromHeader(authHeader);
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        verifyOrderOwnership(order, user.getId());

        Map<String, Object> m = new HashMap<>();
        m.put("id", order.getId());
        m.put("status", order.getStatus());
        m.put("paymentMethod", order.getPaymentMethod());
        m.put("paymentStatus", paymentStatusOf(order));
        m.put("totalAmount", order.getTotalAmount());
        m.put("subTotal", order.getSubTotal());
        m.put("tax", order.getTax());
        m.put("deliveryCharge", order.getDeliveryCharge());
        m.put("giftWrapCharge", order.getGiftWrapCharge());
        m.put("pricesIncludeTax", order.isTaxInclusive());
        m.put("noGst", order.soldWithoutGst());
        m.put("trackingNumber", order.getTrackingNumber());
        m.put("courier", order.getCourier());
        m.put("trackingUrl", order.getShiprocketShipmentId() != null
                ? ShiprocketService.publicTrackingUrl(order.getTrackingNumber()) : null);
        m.put("createdAt", order.getCreatedAt() != null ? order.getCreatedAt().toString() : null);

        if (order.getAddress() != null) {
            Address addr = order.getAddress();
            Map<String, Object> shippingAddress = new HashMap<>();
            shippingAddress.put("name", addr.getFullName());
            shippingAddress.put("address", formatAddress(addr));
            shippingAddress.put("city", addr.getCity());
            shippingAddress.put("state", addr.getState());
            shippingAddress.put("pincode", addr.getPincode());
            m.put("shippingAddress", shippingAddress);
        }

        return m;
    }

    public Map<String, Object> getOrderTracking(Long orderId, String authHeader) {
        User user = extractUserFromHeader(authHeader);
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        verifyOrderOwnership(order, user.getId());
        return courierTrackingService.getTrackingInfo(order);
    }

    public InvoiceResponse getInvoice(Long orderId, String authHeader) {
        User user = extractUserFromHeader(authHeader);
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        verifyOrderOwnership(order, user.getId());

        InvoiceResponse invoice = new InvoiceResponse();
        invoice.setOrderId(order.getId().toString());
        invoice.setCustomerName(order.getUser().getFullName());
        invoice.setCustomerEmail(order.getUser().getEmail());
        invoice.setPhone(order.getUser().getPhone());

        if (order.getAddress() != null) {
            Address addr = order.getAddress();
            invoice.setAddress(formatAddress(addr));
        }

        invoice.setOrderDate(order.getCreatedAt() != null ? order.getCreatedAt().toString() : "");
        invoice.setStatus(order.getStatus());

        double subtotal = order.getItems().stream()
                .mapToDouble(i -> i.getPrice() * i.getQuantity()).sum();

        // Report what the customer was actually charged. This used to recompute tax at a flat
        // 12% and re-add up the total, so the invoice could disagree with the payment - it
        // ignored the resolved GST rates, any discount, and the delivery charge on the order.
        LocalDate supplyDate = order.getCreatedAt() != null
                ? order.getCreatedAt().toLocalDate() : LocalDate.now();
        double tax = order.getTax() != null
                ? order.getTax()
                : legacyGstOnItems(order.getItems(), supplyDate);
        double deliveryCharge = order.getDeliveryCharge() != null
                ? order.getDeliveryCharge()
                : (subtotal >= 500 ? 0 : 40);

        invoice.setSubtotal(subtotal);
        invoice.setTax(tax);
        invoice.setTaxIncluded(order.isTaxInclusive());
        invoice.setNoGst(order.soldWithoutGst());
        invoice.setDeliveryCharge(deliveryCharge);
        invoice.setGiftWrapCharge(order.getGiftWrapCharge() != null ? order.getGiftWrapCharge() : 0);
        invoice.setTotalAmount(order.getTotalAmount());
        invoice.setPaymentMethod(order.getPaymentMethod());

        List<Map<String, Object>> items = order.getItems().stream().map(i -> {
            Map<String, Object> m = new HashMap<>();
            m.put("name", i.getProduct().getName());
            m.put("quantity", i.getQuantity());
            m.put("price", i.getPrice());
            m.put("subtotal", i.getPrice() * i.getQuantity());
            return m;
        }).collect(Collectors.toList());
        invoice.setItems(items);

        return invoice;
    }

    public OrderTimelineResponse getOrderTimeline(Long orderId, String authHeader) {
        User user = extractUserFromHeader(authHeader);
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        verifyOrderOwnership(order, user.getId());

        OrderTimelineResponse response = new OrderTimelineResponse();
        response.setOrderId(order.getId().toString());
        response.setCurrentStatus(order.getStatus());

        List<Map<String, Object>> events = order.getTimeline().stream()
                .sorted(Comparator.comparing(OrderTimeline::getTimestamp, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(t -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("status", t.getStatus());
                    m.put("message", t.getMessage());
                    m.put("timestamp", t.getTimestamp() != null ? t.getTimestamp().toString() : null);
                    return m;
                }).collect(Collectors.toList());
        response.setEvents(events);

        return response;
    }

    public Page<Order> getAllOrders(Pageable pageable) {
        return orderRepo.findAll(pageable);
    }

    public Page<Order> getAllOrders(Pageable pageable, String status) {
        if (status == null || status.isBlank()) {
            return orderRepo.findAll(pageable);
        }
        return orderRepo.findByStatus(status, pageable);
    }

    public List<Order> getAllOrders() {
        return orderRepo.findAll();
    }

    public static final Set<String> ALLOWED_ORDER_STATUSES =
            Set.of("PLACED", "CONFIRMED", "PACKED", "SHIPPED", "DELIVERED", "CANCELLED", "REFUNDED");

    @Transactional
    public Order updateOrderStatus(Long orderId, String status) {
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));

        if (status == null || !ALLOWED_ORDER_STATUSES.contains(status)) {
            throw new InvalidOrderStatusException(status);
        }

        List<String> progression = List.of("PLACED", "CONFIRMED", "PACKED", "SHIPPED", "DELIVERED");
        String current = order.getStatus();
        // CANCELLED/REFUNDED sit outside the normal progression list, so the check above would
        // otherwise be skipped entirely for them, letting a cancelled order be "progressed"
        // straight to SHIPPED/DELIVERED.
        if (("CANCELLED".equals(current) || "REFUNDED".equals(current)) && progression.contains(status)) {
            throw new RuntimeException("Cannot move from " + current + " to " + status);
        }
        if (progression.contains(current) && progression.contains(status)) {
            if (progression.indexOf(status) <= progression.indexOf(current)) {
                throw new RuntimeException("Cannot move from " + current + " to " + status);
            }
        }
        // This generic endpoint can also be used to cancel an order, so it needs the same
        // terminal-state guard cancelOrder/adminCancelOrder already enforce - otherwise a paid
        // order could be re-cancelled repeatedly, restoring stock and refunding it each time.
        if ("CANCELLED".equals(status) && TERMINAL_ORDER_STATUSES.contains(current)) {
            throw new RuntimeException("Order cannot be cancelled - current status is " + current);
        }

        order.setStatus(status);
        if ("DELIVERED".equals(status)) {
            // Same moment as markDelivered: stamp the delivery and, for cash on delivery, record the cash.
            if (order.getDeliveredAt() == null) order.setDeliveredAt(LocalDateTime.now());
            collectCodOnDelivery(order);
        }

        OrderTimeline timeline = new OrderTimeline();
        timeline.setOrder(order);
        timeline.setStatus(status);
        timeline.setMessage("Order status updated to " + status);
        timeline.setTimestamp(LocalDateTime.now());
        order.getTimeline().add(timeline);

        Order saved = orderRepo.save(order);

        auditService.log(order.getUser().getId(), order.getUser().getEmail(),
                "ORDER_STATUS_" + status, "Order", orderId,
                "Order #" + orderId + " status updated to " + status, null);

        switch (status) {
            case "DELIVERED":
                notificationService.sendOrderDelivered(order.getUser().getEmail(), orderId.toString());
                try { gstInvoiceService.updateInvoiceStatusByOrderId(orderId, "DELIVERED"); } catch (Exception e) { System.err.println("Invoice status update skipped: " + e.getMessage()); }
                break;
            case "SHIPPED":
                notificationService.sendOrderShipped(order.getUser().getEmail(), orderId.toString());
                try { gstInvoiceService.updateInvoiceStatusByOrderId(orderId, "DISPATCHED"); } catch (Exception e) { System.err.println("Invoice status update skipped: " + e.getMessage()); }
                break;
            case "CANCELLED":
                for (OrderItem item : order.getItems()) {
                    Product product = item.getProduct();
                    if (product != null) {
                        inventoryService.restoreForCancelledOrder(product, item.getVariant(), item.getQuantity(), orderId);
                    }
                }
                Refund cancelRefund = null;
                if (order.isPaid()) {
                    cancelRefund = paymentService.processRefundForOrder(orderId, order.getTotalAmount(), "Order cancelled by admin");
                }
                notificationService.sendOrderCancelled(order, "Order cancelled by admin", cancelRefund);
                announceCancelled(order);
                break;
        }

        notificationService.createNotification(order.getUser().getId(), "ORDER",
                "Order " + status,
                "Your order #" + orderId + " has been " + status.toLowerCase() + ".");

        return saved;
    }

    private static final Set<String> TERMINAL_ORDER_STATUSES = Set.of("CANCELLED", "REFUNDED", "DELIVERED");

    public Order cancelOrder(Long orderId) {
        return cancelOrder(orderId, null);
    }

    @Transactional
    public Order cancelOrder(Long orderId, String reason) {
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        if (TERMINAL_ORDER_STATUSES.contains(order.getStatus())) {
            throw new RuntimeException("Order cannot be cancelled - current status is " + order.getStatus());
        }
        boolean hadReason = reason != null && !reason.isBlank();

        for (OrderItem item : order.getItems()) {
            Product product = item.getProduct();
            if (product != null) {
                inventoryService.restoreForCancelledOrder(product, item.getVariant(), item.getQuantity(), orderId);
            }
        }

        order.setStatus("CANCELLED");

        OrderTimeline timeline = new OrderTimeline();
        timeline.setOrder(order);
        timeline.setStatus("CANCELLED");
        timeline.setMessage(hadReason ? "Order cancelled: " + reason : "Order cancelled");
        timeline.setTimestamp(LocalDateTime.now());
        order.getTimeline().add(timeline);

        // A prepaid order being cancelled needs its money back, not just its stock - this
        // mirrors refundOrder's own record-creation exactly so cancellation-triggered refunds
        // show up the same way a manually-issued one would.
        Refund refund = null;
        if (order.isPaid()) {
            refund = paymentService.processRefundForOrder(orderId, order.getTotalAmount(),
                    hadReason ? "Order cancelled: " + reason : "Order cancelled");
        }

        Order saved = orderRepo.save(order);
        notificationService.sendOrderCancelled(order, reason, refund);
        announceCancelled(order);
        notificationService.createNotification(order.getUser().getId(), "ORDER",
                "Order Cancelled",
                "Your order #" + orderId + " has been cancelled successfully.");

        // Auto-generate a credit note reversing GST on the cancelled order (best-effort).
        try {
            creditNoteService.generateFullCreditNote(orderId,
                    hadReason ? "Order cancelled: " + reason : "Order cancelled", null);
        } catch (Exception e) {
            System.err.println("Auto credit note generation skipped for cancelled order " + orderId + ": " + e.getMessage());
        }

        return saved;
    }

    @Transactional
    public Order refundOrder(Long orderId) {
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        if (!order.isPaid()) {
            throw new RuntimeException("Cannot refund an order that was never paid");
        }
        if ("REFUNDED".equals(order.getStatus())) {
            throw new RuntimeException("Order has already been refunded");
        }
        order.setStatus("REFUNDED");

        paymentService.processRefundForOrder(orderId, order.getTotalAmount(), "Customer requested refund");

        Order saved = orderRepo.save(order);

        // Auto-generate a credit note reversing GST on the refunded order (best-effort).
        try {
            creditNoteService.generateFullCreditNote(orderId, "Customer requested refund", null);
        } catch (Exception e) {
            System.err.println("Auto credit note generation skipped for refunded order " + orderId + ": " + e.getMessage());
        }

        return saved;
    }

    public Order getOrderById(Long orderId) {
        return orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
    }

    @Transactional
    public Map<String, Object> placeOrder(String authHeader, Map<String, Object> body) {
        User user = extractUserFromHeader(authHeader);

        // Checkout sends an addressId when the customer picked one of their saved addresses.
        // The saved row is the shipping record then - never a fresh copy of it - so repeat
        // checkouts keep reusing the same address instead of accumulating lookalike rows.
        Object addressIdRaw = body.get("addressId");
        Address address;
        if (addressIdRaw != null && !addressIdRaw.toString().isBlank()) {
            Long addressId = Long.valueOf(addressIdRaw.toString());
            address = addressRepo.findById(addressId)
                    .orElseThrow(() -> new RuntimeException("Address not found"));
            if (!address.getUser().getId().equals(user.getId())) {
                throw new RuntimeException("Access denied: this address does not belong to you");
            }
        } else {
            address = new Address();
            address.setFullName((String) body.getOrDefault("fullName", user.getFullName()));
            address.setPhone((String) body.getOrDefault("phone", user.getPhone()));
            address.setLine1((String) body.get("line1"));
            address.setLine2((String) body.get("line2"));
            address.setStreet((String) body.get("street"));
            address.setCity((String) body.get("city"));
            address.setState((String) body.get("state"));
            address.setPincode((String) body.get("pincode"));
            Object country = body.get("country");
            address.setCountry(country != null ? country.toString() : "India");
        }

        // B2B supply: optional buyer GSTIN + registered legal name captured at checkout. When a
        // GSTIN is supplied it must be structurally valid, otherwise the B2B classification and
        // the buyer's ITC claim would rest on a bad identifier.
        String buyerGstin = (String) body.get("buyerGstin");
        String buyerLegalName = (String) body.get("buyerLegalName");
        boolean wantsB2b = buyerGstin != null && !buyerGstin.isBlank()
                && !"URP".equalsIgnoreCase(buyerGstin.trim());
        if (wantsB2b) {
            GstComplianceUtil.validateGstin(buyerGstin);
        }

        String paymentMethod = (String) body.getOrDefault("paymentMethod", "COD");
        String promoCode = (String) body.get("promoCode");
        boolean giftWrap = Boolean.TRUE.equals(body.get("giftWrap"))
                || "true".equalsIgnoreCase(String.valueOf(body.get("giftWrap")));
        Order order = placeOrder(user.getUsername(), address, paymentMethod, promoCode, giftWrap);
        // Bill-to / ship-to under section 10(1)(b): the buyer is having the goods sent to
        // somebody else. It moves the place of supply to the buyer's own state, so it has to be
        // declared rather than guessed from the addresses - and it only exists for a registered
        // buyer, because the rule turns on a third person's principal place of business and an
        // unregistered buyer has none.
        boolean billToShipTo = Boolean.TRUE.equals(body.get("billToShipTo"));
        if (billToShipTo && !wantsB2b) {
            throw new RuntimeException("A bill-to / ship-to order needs the buyer's GSTIN. "
                    + "Section 10(1)(b) puts the place of supply at the buyer's registered place "
                    + "of business, so there has to be one.");
        }
        String consigneeName = (String) body.get("consigneeName");
        if (billToShipTo && (consigneeName == null || consigneeName.isBlank())) {
            throw new RuntimeException("Tell us who is receiving the goods. Rule 46(o) requires "
                    + "the consignee's name and address when they are not the buyer.");
        }
        // The e-invoice and e-way bill need the consignee's GSTIN on a bill-to / ship-to
        // supply, or "URP" when they have none. A blank answer means unregistered.
        String consigneeGstin = (String) body.get("consigneeGstin");
        consigneeGstin = consigneeGstin == null || consigneeGstin.isBlank()
                ? "URP" : consigneeGstin.trim().toUpperCase();
        if (billToShipTo && !"URP".equals(consigneeGstin)) {
            GstComplianceUtil.validateGstin(consigneeGstin);
        }

        if (wantsB2b) {
            order.setBuyerGstin(buyerGstin.trim().toUpperCase());
            if (buyerLegalName != null && !buyerLegalName.isBlank()) {
                order.setBuyerLegalName(buyerLegalName.trim());
            }
            order.setBillToShipTo(billToShipTo);
            if (billToShipTo) {
                order.setConsigneeName(consigneeName.trim());
                order.setConsigneeAddress((String) body.get("consigneeAddress"));
                order.setConsigneeGstin(consigneeGstin);
            }
            orderRepo.save(order);
        }

        // Online-payment checkouts verify the Razorpay charge (POST /api/payment/verify) BEFORE
        // this order exists, so the Payment row is saved with order_id still NULL. Link it here by
        // the Razorpay identifiers the frontend echoes back, or the payment is never associated
        // with the order - and a later refund (which looks the payment up by order id) would then
        // silently record "COMPLETED" without ever moving money back.
        String rzpOrderId = (String) body.get("razorpayOrderId");
        String rzpPaymentId = (String) body.get("paymentId");
        if ((rzpOrderId != null && !rzpOrderId.isBlank()) || (rzpPaymentId != null && !rzpPaymentId.isBlank())) {
            Optional<Payment> paymentOpt = rzpOrderId != null && !rzpOrderId.isBlank()
                    ? paymentRepo.findByRazorpayOrderId(rzpOrderId) : Optional.empty();
            if (paymentOpt.isEmpty() && rzpPaymentId != null && !rzpPaymentId.isBlank()) {
                paymentOpt = paymentRepo.findByRazorpayPaymentId(rzpPaymentId);
            }
            if (paymentOpt.isPresent()) {
                Payment payment = paymentOpt.get();
                if (payment.getStatus() != null && payment.getStatus().contains("NO_ORDER")) {
                    throw new RuntimeException("This payment was refunded because no order was placed in time");
                }
                if (Math.abs(payment.getAmount() - order.getTotalAmount()) > 1.0) {
                    throw new RuntimeException("Paid amount does not match the order total");
                }
                if (payment.getOrderId() == null) {
                    payment.setOrderId(order.getId());
                    paymentRepo.save(payment);
                    if ("COD_PENDING".equals(payment.getStatus())) {
                        // The customer chose cash on delivery inside Razorpay's checkout. Nothing
                        // has been paid yet: the order stays unpaid until the cash is collected.
                        order.setPaymentMethod("COD");
                    } else {
                        order.setPaid(true);
                        // The COD button opens Razorpay, where the customer may still pay online.
                        // Whatever actually happened decides the method, not the button pressed.
                        if (isCodOrder(order)) order.setPaymentMethod("ONLINE");
                    }
                    orderRepo.save(order);
                }
            }
        }

        // Only cash on delivery may be placed without a verified online payment. Anything else
        // that arrives unpaid (no payment sent, or one already used for another order) is
        // refused; this method is transactional, so the order and its stock deduction roll back.
        if (codLimitService != null) {
            if (isCodOrder(order) && !codLimitService.codEnabled()) {
                throw new RuntimeException("Cash on delivery is currently unavailable. Please pay online for this order.");
            }
            if (!isCodOrder(order) && !codLimitService.onlineEnabled()) {
                throw new RuntimeException("Online payment is currently unavailable. Please choose cash on delivery.");
            }
        }
        if (isCodOrder(order)) {
            CodLimitService.Limits limits = codLimits();
            if (!limits.allows(order.getTotalAmount())) {
                throw new RuntimeException("Cash on delivery is available for orders from Rs "
                        + Math.round(limits.min()) + (limits.max() > 0 ? " to Rs " + Math.round(limits.max()) : " upwards")
                        + ". Please pay online for this order.");
            }
        }
        if (!isCodOrder(order) && !order.isPaid()) {
            throw new RuntimeException("Payment has not been verified for this order, so it cannot be placed.");
        }

        Map<String, Object> result = new HashMap<>();
        result.put("id", order.getId());
        result.put("status", order.getStatus());
        result.put("totalAmount", order.getTotalAmount());
        return result;
    }

    /** Cash on delivery: the order was placed with the COD payment method. */
    /** Edited in Platform Settings; null only in unit tests, where the property defaults below apply. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CodLimitService codLimitService;

    @org.springframework.beans.factory.annotation.Value("${cod.min-order-value:0}")
    private double codMinOrderValue;

    @org.springframework.beans.factory.annotation.Value("${cod.max-order-value:0}")
    private double codMaxOrderValue;

    private CodLimitService.Limits codLimits() {
        return codLimitService != null
                ? codLimitService.current()
                : new CodLimitService.Limits(codMinOrderValue, codMaxOrderValue);
    }

    private static boolean isCodOrder(Order order) {
        return order.getPaymentMethod() != null
                && order.getPaymentMethod().toUpperCase(java.util.Locale.ROOT).contains("COD");
    }

    /**
     * What the customer sees as the payment state. A COD order is not "pending payment" in the
     * usual sense - nothing is owed online - so it reads COD_PENDING (pay the courier at the door)
     * until delivery, and COD_COLLECTED once the cash has been recorded.
     */
    private static String paymentStatusOf(Order order) {
        if (isCodOrder(order)) {
            if (order.isPaid()) return "COD_COLLECTED";
            return "CANCELLED".equals(order.getStatus()) ? "CANCELLED" : "COD_PENDING";
        }
        return order.isPaid() ? "PAID" : "PENDING";
    }

    /**
     * A COD order stays unpaid while it is on its way; the cash is collected at the door, so
     * delivery is the moment it becomes paid. This records that collection once: an order that is
     * already paid, or that already has a payment row, is left exactly as it is, so a repeated
     * delivery update cannot book the cash twice. The payment row has no Razorpay id, which is
     * how a later return is recognised as needing a manual refund (see PaymentService).
     */
    private void collectCodOnDelivery(Order order) {
        if (!isCodOrder(order) || order.isPaid()) return;
        Optional<Payment> existing = paymentRepo.findByOrderId(order.getId());
        if (existing.isPresent()) {
            // Cash on delivery chosen in Razorpay's checkout: its pending record is settled now.
            Payment pending = existing.get();
            if ("COD_PENDING".equals(pending.getStatus())) {
                pending.setStatus("COD_COLLECTED");
                pending.setPaidAt(LocalDateTime.now());
                paymentRepo.save(pending);
                order.setPaid(true);
            }
            return;
        }
        Payment payment = new Payment();
        payment.setOrderId(order.getId());
        payment.setAmount(order.getTotalAmount());
        payment.setCurrency("INR");
        payment.setStatus("COD_COLLECTED");
        payment.setReceipt("COD-" + order.getId());
        payment.setPaidAt(LocalDateTime.now());
        paymentRepo.save(payment);
        order.setPaid(true);
    }

    public void autoGenerateGstInvoice(Long orderId) {
        try {
            Order order = orderRepo.findById(orderId).orElse(null);
            if (order == null || order.getSellerId() == null) {
                return;
            }
            Long sellerId = order.getSellerId();
            // Seller's own GST config, then their registration; products the store lists
            // itself go out under the store's own registration.
            String sellerGstin = new SellerGstinResolver(gstConfigRepo, sellerRegRepo, userRepo)
                    .gstinOf(sellerId).orElse(null);
            if (sellerGstin == null && order.soldWithoutGst()) {
                // Sold while the store is not registered under GST: a plain bill, no tax invoice.
                log.info("Order {} was sold without GST (store not registered); no tax invoice.", orderId);
                return;
            }
            if (sellerGstin != null) {
                // Pass the buyer GSTIN captured at checkout so auto-generated invoices for B2B
                // supplies are classified as B2B (ITC-eligible) instead of defaulting to B2C/URP.
                String buyerGstin = order.getBuyerGstin();
                if (buyerGstin == null || buyerGstin.isBlank() || "URP".equalsIgnoreCase(buyerGstin.trim())) {
                    buyerGstin = null;
                }
                gstInvoiceService.generateInvoiceFromOrder(orderId, sellerId, sellerGstin, buyerGstin);
            } else {
                // The commonest reason no invoice exists, and it used to leave no trace at all:
                // an unregistered seller silently skipped the whole block, so orders accumulated
                // with nothing to issue. A seller below the threshold genuinely cannot raise a
                // tax invoice, but that has to be visible rather than inferred from an absence.
                log.warn("No GST invoice for order {}: seller {} has no GSTIN recorded, so no tax "
                        + "invoice can be raised. If they are registered, add it in the seller's "
                        + "GST configuration; if not, this order has no tax invoice by design.",
                        orderId, sellerId);
            }
        } catch (Exception e) {
            // Never fail the order over invoicing - the customer has paid and the goods are sold.
            // But this is a compliance failure, not a footnote, so it is logged as one rather
            // than printed to stderr where nothing collects it.
            log.error("GST invoice generation FAILED for order {}: {}. The order stands and needs "
                    + "an invoice raising by hand.", orderId, e.getMessage(), e);
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getOrdersByHeader(String authHeader, String status) {
        User user = extractUserFromHeader(authHeader);
        List<Order> orders = getOrders(user.getUsername());
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            orders = orders.stream().filter(o -> status.equalsIgnoreCase(o.getStatus())).toList();
        }
        return orders.stream().map(o -> {
            Map<String, Object> m = new HashMap<>();
            m.put("id", o.getId());
            m.put("orderId", o.getId().toString());
            m.put("status", o.getStatus());
            m.put("totalAmount", o.getTotalAmount());
            m.put("createdAt", o.getCreatedAt() != null ? o.getCreatedAt().toString() : null);
            m.put("paymentMethod", o.getPaymentMethod());

            List<Map<String, Object>> items = o.getItems().stream().map(item -> {
                Map<String, Object> im = new HashMap<>();
                im.put("id", item.getId());
                im.put("quantity", item.getQuantity());
                im.put("price", item.getPrice());
                if (item.getVariant() != null && item.getVariant().getVariantValue() != null) {
                    im.put("variantLabel", (item.getVariant().getVariantType() != null
                            ? item.getVariant().getVariantType() + ": " : "") + item.getVariant().getVariantValue());
                }
                Product product = item.getProduct();
                if (product != null) {
                    im.put("productId", product.getId());
                    im.put("productName", product.getName());
                    String imageUrl = "";
                    if (product.getImages() != null && !product.getImages().isEmpty()) {
                        imageUrl = product.getImages().get(0).getUrl();
                    }
                    im.put("productImage", imageUrl);
                } else {
                    im.put("productName", "Product is no longer available");
                }
                return im;
            }).collect(Collectors.toList());
            m.put("items", items);

            return m;
        }).toList();
    }

    public Resource generateInvoicePdf(Long orderId, String authHeader) {
        InvoiceResponse invoice = getInvoice(orderId, authHeader);
        byte[] pdfBytes = invoicePdfService.generatePdf(invoice);
        return new ByteArrayResource(pdfBytes);
    }

    private void verifyOrderOwnership(Order order, Long userId) {
        if (!order.getUser().getId().equals(userId)) {
            throw new RuntimeException("Order not found");
        }
    }

    // @Transactional here (not just on the cancelOrder(Long) it calls) matters: that inner
    // call is a same-class self-invocation, which bypasses Spring's proxy and silently ignores
    // its own @Transactional. Without an active transaction/session from this outer method,
    // the lazy-loaded order.getTimeline()/getItems() inside it fail once the session closes.
    public Map<String, Object> cancelOrder(String authHeader, Long orderId) {
        return cancelOrder(authHeader, orderId, null);
    }

    @Transactional
    public Map<String, Object> cancelOrder(String authHeader, Long orderId, String reason) {
        User user = extractUserFromHeader(authHeader);
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        verifyOrderOwnership(order, user.getId());
        // Customer self-service cancellation only - once an order has shipped it's out for
        // delivery and can't be unilaterally pulled back the way an unshipped one can. Admins
        // retain the ability to cancel a shipped order via adminCancelOrder for exceptions.
        if ("SHIPPED".equals(order.getStatus())) {
            throw new RuntimeException("This order has already been shipped and can no longer be cancelled");
        }
        Order o = cancelOrder(orderId, reason);
        boolean hadReason = reason != null && !reason.isBlank();
        auditService.log(user.getId(), user.getEmail(), "ORDER_CANCELLED",
                "Order", o.getId(),
                "Order #" + o.getId() + " cancelled by customer" + (hadReason ? ": " + reason : ""), null);
        return Map.of("id", o.getId(), "status", o.getStatus());
    }

    // Distinct from cancelOrder: a return only makes sense once an order was actually
    // delivered. It raises a ReturnRequest for admin review instead of unilaterally
    // reversing the order/stock the way cancellation does.
    @Transactional
    /**
     * Answers whether a return can be raised, without raising one and without throwing.
     *
     * The refusal is a normal answer here rather than an error, because the screen asks this for
     * every delivered order it lists and most of the "no" answers are ordinary - the window has
     * simply passed.
     */
    public Map<String, Object> checkReturnEligibility(String authHeader, Long orderId, String reason) {
        User user = extractUserFromHeader(authHeader);
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        verifyOrderOwnership(order, user.getId());
        try {
            return returnEligibilityService.check(order, reason);
        } catch (ReturnEligibilityService.NotReturnableException e) {
            return Map.of("returnable", false, "reason", e.getMessage());
        }
    }

    public Map<String, Object> createReturnRequest(String authHeader, Long orderId, String reason) {
        User user = extractUserFromHeader(authHeader);
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        verifyOrderOwnership(order, user.getId());
        if (reason == null || reason.isBlank()) {
            throw new RuntimeException("A reason is required to request a return");
        }
        // Checks the window and the goods, not just that the order was delivered. Raised before
        // anything is written, so a customer who cannot return is told now rather than after
        // packing a parcel the warehouse will refuse.
        Map<String, Object> terms = returnEligibilityService.check(order, reason);

        ReturnRequest rr = new ReturnRequest();
        rr.setOrder(order);
        rr.setUser(user);
        rr.setReason(reason);
        rr.setStatus("REQUESTED");
        ReturnRequest saved = returnRequestRepo.save(rr);

        auditService.log(user.getId(), user.getEmail(), "RETURN_REQUESTED",
                "Order", orderId,
                "Return requested for order #" + orderId + ": " + reason, null);
        notificationService.createNotification(user.getId(), "ORDER",
                "Return Request Submitted",
                "Your return request for order #" + orderId + " has been submitted.");

        // The return id is what the customer quotes to support, so it is given a readable form
        // rather than leaving them to read out a database key.
        String returnId = "RET-" + saved.getId();
        Map<String, Object> out = new LinkedHashMap<>(terms);
        out.put("id", saved.getId());
        out.put("returnId", returnId);
        out.put("status", saved.getStatus());
        return out;
    }

    @Transactional
    public Order markShipped(Long orderId) {
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        if ("CANCELLED".equals(order.getStatus()) || "REFUNDED".equals(order.getStatus())) {
            throw new RuntimeException("Cannot ship an order that is " + order.getStatus());
        }
        order.setStatus("SHIPPED");
        order.setShippedAt(LocalDateTime.now());

        OrderTimeline timeline = new OrderTimeline();
        timeline.setOrder(order);
        timeline.setStatus("SHIPPED");
        timeline.setMessage("Order has been shipped");
        timeline.setTimestamp(LocalDateTime.now());
        order.getTimeline().add(timeline);

        Order saved = orderRepo.save(order);

        try {
            gstInvoiceService.updateInvoiceStatusByOrderId(orderId, "DISPATCHED");
        } catch (Exception e) {
            System.err.println("Invoice status update skipped for order " + orderId + ": " + e.getMessage());
        }

        auditService.log(order.getUser().getId(), order.getUser().getEmail(),
                "ORDER_SHIPPED", "Order", orderId,
                "Order #" + orderId + " has been shipped", null);

        notificationService.sendOrderShipped(order.getUser().getEmail(), orderId.toString());
        notificationService.createNotification(order.getUser().getId(), "ORDER",
                "Order Shipped", "Your order #" + orderId + " has been shipped.");
        return saved;
    }

    @Transactional
    public Order markDelivered(Long orderId) {
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        if ("CANCELLED".equals(order.getStatus()) || "REFUNDED".equals(order.getStatus())) {
            throw new RuntimeException("Cannot deliver an order that is " + order.getStatus());
        }
        if ("DELIVERED".equals(order.getStatus())) {
            // Already delivered: a repeat (a courier retry, a second click) must not send the
            // notifications again or collect the cash a second time.
            return order;
        }
        order.setStatus("DELIVERED");
        order.setDeliveredAt(LocalDateTime.now());
        collectCodOnDelivery(order);

        OrderTimeline timeline = new OrderTimeline();
        timeline.setOrder(order);
        timeline.setStatus("DELIVERED");
        timeline.setMessage("Order has been delivered successfully");
        timeline.setTimestamp(LocalDateTime.now());
        order.getTimeline().add(timeline);

        Order saved = orderRepo.save(order);

        try {
            gstInvoiceService.updateInvoiceStatusByOrderId(orderId, "DELIVERED");
        } catch (Exception e) {
            System.err.println("Invoice status update skipped for order " + orderId + ": " + e.getMessage());
        }

        auditService.log(order.getUser().getId(), order.getUser().getEmail(),
                "ORDER_DELIVERED", "Order", orderId,
                "Order #" + orderId + " has been delivered", null);

        notificationService.sendOrderDelivered(order.getUser().getEmail(), orderId.toString());
        notificationService.createNotification(order.getUser().getId(), "ORDER",
                "Order Delivered", "Your order #" + orderId + " has been delivered.");
        return saved;
    }

    @Transactional
    public Order adminCancelOrder(Long orderId) {
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        if (TERMINAL_ORDER_STATUSES.contains(order.getStatus())) {
            throw new RuntimeException("Order cannot be cancelled - current status is " + order.getStatus());
        }
        order.setStatus("CANCELLED");

        OrderTimeline timeline = new OrderTimeline();
        timeline.setOrder(order);
        timeline.setStatus("CANCELLED");
        timeline.setMessage("Order cancelled by admin");
        timeline.setTimestamp(LocalDateTime.now());
        order.getTimeline().add(timeline);

        for (OrderItem item : order.getItems()) {
            Product product = item.getProduct();
            if (product != null) {
                inventoryService.restoreForCancelledOrder(product, item.getVariant(), item.getQuantity(), orderId);
            }
        }

        Refund refund = null;
        if (order.isPaid()) {
            refund = paymentService.processRefundForOrder(orderId, order.getTotalAmount(), "Order cancelled by admin");
        }

        Order saved = orderRepo.save(order);

        auditService.log(order.getUser().getId(), order.getUser().getEmail(),
                "ORDER_ADMIN_CANCELLED", "Order", orderId,
                "Order #" + orderId + " cancelled by admin", null);

        notificationService.sendOrderCancelled(order, "Order cancelled by admin", refund);
        announceCancelled(order);
        notificationService.createNotification(order.getUser().getId(), "ORDER",
                "Order Cancelled", "Your order #" + orderId + " has been cancelled by admin.");
        return saved;
    }

    @Transactional
    public Order assignCourier(Long orderId, String courier, String trackingNumber) {
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with id: " + orderId));
        order.setCourier(courier);
        if (trackingNumber != null && !trackingNumber.isEmpty()) {
            order.setTrackingNumber(trackingNumber);
        }

        OrderTimeline timeline = new OrderTimeline();
        timeline.setOrder(order);
        timeline.setStatus("COURIER_ASSIGNED");
        timeline.setMessage("Courier assigned: " + courier
                + (trackingNumber != null && !trackingNumber.isEmpty() ? " (Tracking: " + trackingNumber + ")" : ""));
        timeline.setTimestamp(LocalDateTime.now());
        order.getTimeline().add(timeline);

        return orderRepo.save(order);
    }

    public AdminDashboardResponse getAdminDashboard() {
        AdminDashboardResponse dashboard = new AdminDashboardResponse();

        List<Order> allOrders = orderRepo.findAll();
        dashboard.setTotalOrders(allOrders.size());

        double revenue = allOrders.stream()
                .filter(o -> !"CANCELLED".equals(o.getStatus()) && !"REFUNDED".equals(o.getStatus()))
                .mapToDouble(Order::getTotalAmount).sum();
        dashboard.setTotalRevenue(revenue);

        dashboard.setTotalProducts(productRepo.count());
        dashboard.setTotalUsers(userRepo.count());

        Map<String, Long> orderStatusCounts = allOrders.stream()
                .collect(Collectors.groupingBy(Order::getStatus, Collectors.counting()));
        dashboard.setOrdersByStatus(orderStatusCounts);

        dashboard.setPendingOrders(orderStatusCounts.getOrDefault("PLACED", 0L)
                + orderStatusCounts.getOrDefault("PROCESSING", 0L));
        dashboard.setShippedOrders(orderStatusCounts.getOrDefault("SHIPPED", 0L));
        dashboard.setDeliveredOrders(orderStatusCounts.getOrDefault("DELIVERED", 0L));
        dashboard.setCancelledOrders(orderStatusCounts.getOrDefault("CANCELLED", 0L));

        Double totalRefund = refundRepo.getTotalRefundAmount();
        dashboard.setRefundAmount(totalRefund != null ? totalRefund : 0);
        Long totalRefundCount = refundRepo.getTotalRefundCount();
        dashboard.setRefundCount(totalRefundCount != null ? totalRefundCount : 0);

        List<Map<String, Object>> recentOrders = orderRepo.getRecentOrders().stream()
                .limit(10).map(o -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", o.getId());
                    m.put("customer", o.getUser().getFullName());
                    m.put("amount", o.getTotalAmount());
                    m.put("status", o.getStatus());
                    m.put("date", o.getCreatedAt() != null ? o.getCreatedAt().toString() : "");
                    return m;
                }).collect(Collectors.toList());
        dashboard.setRecentOrders(recentOrders);

        List<Map<String, Object>> topProducts = productRepo.findByActiveTrue().stream()
                .sorted((a, b) -> Long.compare(b.getViewCount() != null ? b.getViewCount() : 0,
                        a.getViewCount() != null ? a.getViewCount() : 0))
                .limit(5).map(p -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", p.getId());
                    m.put("name", p.getName());
                    m.put("price", p.getPrice());
                    m.put("views", p.getViewCount());
                    return m;
                }).collect(Collectors.toList());
        dashboard.setTopProducts(topProducts);

        return dashboard;
    }
}

