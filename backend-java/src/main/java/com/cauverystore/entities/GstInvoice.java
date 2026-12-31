package com.cauverystore.entities;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "gst_invoices")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class GstInvoice {
    public static final String COMPLIANCE_VERIFIED = "RATES_VERIFIED";
    public static final String COMPLIANCE_FALLBACK = "FALLBACK_USED";

    // These two constants were inserted between the annotations and the field they belong to,
    // so @Id ended up on a static String. Hibernate ignores statics, concluded the entity had
    // no identifier, and refused to build the EntityManagerFactory - which fails the whole
    // application, not just invoicing.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String invoiceNumber;

    @Column(columnDefinition = "TEXT")
    private String irn;
    @Column(columnDefinition = "TEXT")
    private String qrCode;
    @Column(columnDefinition = "TEXT")
    private String ackNo;
    @Column(columnDefinition = "TEXT")
    private String ackDate;

    @Column(nullable = false)
    private Long orderId;

    private Long sellerId;

    private Long customerId;

    @Column(columnDefinition = "TEXT")
    private String customerEmail;

    @Column(nullable = false)
    private String sellerGstin;

    @Column(nullable = false)
    private String buyerGstin;

    @Column(columnDefinition = "TEXT")
    private String buyerName;
    @Column(columnDefinition = "TEXT")
    private String buyerAddress;
    private String buyerStateCode;

    /**
     * The buyer's PAN and, where they trade on one instead of a GSTIN, their enrolment number
     * under Notification 34/2023.
     *
     * Snapshotted onto the invoice like everything else that identifies a party, so a customer
     * later correcting their profile does not rewrite who an issued invoice was made out to.
     */
    @Column(name = "buyer_pan", length = 10)
    private String buyerPan;

    @Column(name = "buyer_enrolment_number", length = 20)
    private String buyerEnrolmentNumber;

    @Column(columnDefinition = "TEXT")
    private String deliveryAddress;
    private String deliveryStateCode;

    @Column(nullable = false)
    private LocalDate invoiceDate;

    @Column(nullable = false)
    private Double taxableAmount;

    @Column(nullable = false)
    private Double cgstRate;
    private Double cgstAmount;

    @Column(nullable = false)
    private Double sgstRate;
    private Double sgstAmount;

    private Double igstRate;
    private Double igstAmount;

    @Column(nullable = false)
    private Double totalTax;

    /**
     * Total compensation cess across all lines, reported separately from GST in the returns and
     * printed as its own total on the invoice. Zero for an invoice with no cess-bearing goods.
     */
    private Double totalCess = 0.0;

    @Column(nullable = false)
    private Double totalAmount;

    private Double tcsAmount;
    /** Copied from the configuration when the invoice is raised, so a later rate change
     *  never rewrites what was actually collected. 0.5% since Notif. 15/2024-CT (10-07-2024). */
    private Double tcsRate = 0.5;

    @Column(columnDefinition = "TEXT")
    private String placeOfSupply;
    private Boolean isInterState = false;

    /**
     * A bill-to / ship-to supply under section 10(1)(b) of the IGST Act.
     *
     * Where goods are delivered to someone else on the direction of a third person, that third
     * person is deemed to have received them, and the place of supply is <em>their</em>
     * principal place of business - not where the lorry actually stopped.
     *
     * The consequence is counterintuitive enough to be worth stating: a Chennai company buying
     * from a Chennai seller and having the goods sent to their own customer in Bengaluru is an
     * intra-state supply carrying CGST and SGST, even though the goods left the state. Charging
     * IGST because the delivery pin is in Karnataka would give the buyer a credit they cannot
     * use, since IGST paid on a supply whose place of supply is Tamil Nadu is not creditable
     * against their Tamil Nadu output.
     *
     * It cannot be inferred from the addresses. The same two pin codes describe a wholly
     * different supply when a registered buyer ships to their own branch - that stays 10(1)(a),
     * place of supply being the branch. Only the buyer knows which it is, so they must say.
     */
    private Boolean billToShipTo = false;

    /**
     * Who physically receives the goods when they are not the buyer. Rule 46(o) requires the
     * name and address of the consignee on a bill-to / ship-to invoice, precisely because the
     * recipient and the person charged are different people.
     */
    @Column(columnDefinition = "TEXT")
    private String consigneeName;

    @Column(columnDefinition = "TEXT")
    private String consigneeAddress;

    /**
     * The consignee's GSTIN on a bill-to / ship-to supply, or "URP" when they are not
     * registered. The IRP has required it in the ship-to details since 1 August 2026.
     */
    private String consigneeGstin;

    /** The consignee's state: their GSTIN's, or their PIN code's when unregistered. */
    private String consigneeStateCode;

    /**
     * True when this intra-state supply came from a Union Territory without a legislature and so
     * carried UTGST instead of SGST. The state component is still stored in the state-tax fields
     * - GSTN reports UTGST under "State/UT Tax" in every return and e-invoice - but the face of
     * the invoice must name it UTGST.
     */
    private Boolean utgstApplied = false;

    private String ewayBillNumber;
    private LocalDate ewayBillExpiry;
    /** NOT_REQUIRED, REQUIRED (to be generated before the goods move) or GENERATED. */
    private String ewayBillStatus;
    private java.time.LocalDateTime ewayBillGeneratedAt;

    private String transporterName;
    private String transporterGstin;
    private String transporterId;
    private String vehicleNumber;
    private String vehicleType = "R";
    private String transportMode = "ROAD";
    private Double distanceKm;
    private LocalDate journeyStartDate;
    private LocalDate journeyEndDate;

    private String status = "DRAFT";

    private String invoiceStatus = "PENDING";

    @Column(columnDefinition = "TEXT")
    private String syncError;

    private Integer syncAttempts = 0;
    private LocalDateTime lastSyncAttempt;

    private Boolean reverseCharge = false;
    private String invoiceCopyType;
    private String supplyType = "GOODS";
    @Column(columnDefinition = "TEXT")
    private String sellerLegalName;
    @Column(columnDefinition = "TEXT")
    private String sellerTradeName;
    @Column(columnDefinition = "TEXT")
    private String sellerAddress;
    private Integer hsnDigits = 4;
    private String invoiceType = "B2C";
    private Boolean itcEligible = false;

    /** True for B2C inter-state invoices whose taxable value exceeds ₹1,00,000 (GSTR-1 6A / B2CL). */
    private Boolean b2cLarge = false;

    private Double discountAmount;
    private Double deliveryCharge;
    private Boolean einvoicingRequired = false;

    /** GSTIN of the e-commerce operator the supply was made through (s.52), if any. */
    private String ecoGstin;

    // Set only when a credit or debit note is sent to the IRP in the shape of an invoice:
    // the document type (INV, CRN, DBN) and the invoice it adjusts. Never stored.
    @Transient
    private String irpDocType = "INV";
    @Transient
    private String precedingInvoiceNumber;
    @Transient
    private LocalDate precedingInvoiceDate;
    @Column(columnDefinition = "TEXT")
    /**
     * The seller's trade type and category as they stood when this invoice was raised.
     *
     * Copied onto the invoice rather than joined from the seller at report time. A seller who
     * changes trade - a wholesaler who starts retailing - must not retrospectively move every
     * invoice they have already issued into a different segment, or last quarter's GST
     * reporting silently stops matching what was filed.
     */
    /**
     * Whether every line on this invoice was taxed at a rate published by CBIC.
     *
     * FALLBACK_USED means at least one line could not be resolved and was charged the fallback
     * rate instead - which is not a lawful rate for anything. Recorded so those invoices can be
     * found and corrected. Without it a wrongly-taxed invoice is indistinguishable from a
     * correct one, which is the worst property a tax record can have: the errors are invisible.
     */
    private String taxComplianceStatus = COMPLIANCE_VERIFIED;

    private String sellerBusinessType;

    private String sellerBusinessCategory;

    /**
     * How the order was paid, and by when it must be.
     *
     * Rule 46 does not list payment terms among the particulars, but an invoice that does not
     * say whether it has been paid is one the buyer's accounts team has to chase the seller
     * about, and it is what every commercial invoice carries. Recorded on the invoice rather
     * than read from the order later, because the order's payment method can change - a COD
     * order settled by card afterwards would otherwise rewrite what an issued invoice says.
     */
    @Column(name = "payment_mode", length = 40)
    private String paymentMode;

    /**
     * Null for anything already paid. Only a supply made on credit has something outstanding,
     * and printing a due date on a prepaid order invites a second payment.
     */
    @Column(name = "payment_due_date")
    private LocalDate paymentDueDate;

    private String supplierSignature;

    /**
     * The signature image printed on this invoice, copied from the seller's profile when it
     * was raised rather than looked up later. A seller who changes or removes their signature
     * must not silently alter every invoice they have already issued.
     */
    @Column(columnDefinition = "TEXT")
    private String supplierSignatureImageUrl;
    @Column(columnDefinition = "TEXT")
    private String signedBy;
    private LocalDate signatureDate;

    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @JsonIgnoreProperties("invoice")
    private List<GstInvoiceItem> items = new ArrayList<>();

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
    public String getIrn() { return irn; }
    public void setIrn(String irn) { this.irn = irn; }
    public String getQrCode() { return qrCode; }
    public void setQrCode(String qrCode) { this.qrCode = qrCode; }
    public String getAckNo() { return ackNo; }
    public void setAckNo(String ackNo) { this.ackNo = ackNo; }
    public String getAckDate() { return ackDate; }
    public void setAckDate(String ackDate) { this.ackDate = ackDate; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public Long getSellerId() { return sellerId; }
    public void setSellerId(Long sellerId) { this.sellerId = sellerId; }
    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public String getCustomerEmail() { return customerEmail; }
    public void setCustomerEmail(String customerEmail) { this.customerEmail = customerEmail; }
    public String getSellerGstin() { return sellerGstin; }
    public void setSellerGstin(String sellerGstin) { this.sellerGstin = sellerGstin; }
    public String getBuyerGstin() { return buyerGstin; }
    public void setBuyerGstin(String buyerGstin) { this.buyerGstin = buyerGstin; }
    public String getBuyerName() { return buyerName; }
    public void setBuyerName(String buyerName) { this.buyerName = buyerName; }
    public String getBuyerAddress() { return buyerAddress; }
    public void setBuyerAddress(String buyerAddress) { this.buyerAddress = buyerAddress; }
    public String getBuyerStateCode() { return buyerStateCode; }
    public void setBuyerStateCode(String buyerStateCode) { this.buyerStateCode = buyerStateCode; }
    public String getDeliveryAddress() { return deliveryAddress; }
    public void setDeliveryAddress(String deliveryAddress) { this.deliveryAddress = deliveryAddress; }
    public String getDeliveryStateCode() { return deliveryStateCode; }
    public void setDeliveryStateCode(String deliveryStateCode) { this.deliveryStateCode = deliveryStateCode; }
    public LocalDate getInvoiceDate() { return invoiceDate; }
    public void setInvoiceDate(LocalDate invoiceDate) { this.invoiceDate = invoiceDate; }
    public Double getTaxableAmount() { return taxableAmount; }
    public void setTaxableAmount(Double taxableAmount) { this.taxableAmount = taxableAmount; }
    public Double getCgstRate() { return cgstRate; }
    public void setCgstRate(Double cgstRate) { this.cgstRate = cgstRate; }
    public Double getCgstAmount() { return cgstAmount; }
    public void setCgstAmount(Double cgstAmount) { this.cgstAmount = cgstAmount; }
    public Double getSgstRate() { return sgstRate; }
    public void setSgstRate(Double sgstRate) { this.sgstRate = sgstRate; }
    public Double getSgstAmount() { return sgstAmount; }
    public void setSgstAmount(Double sgstAmount) { this.sgstAmount = sgstAmount; }
    public Double getIgstRate() { return igstRate; }
    public void setIgstRate(Double igstRate) { this.igstRate = igstRate; }
    public Double getIgstAmount() { return igstAmount; }
    public void setIgstAmount(Double igstAmount) { this.igstAmount = igstAmount; }
    public Double getTotalTax() { return totalTax; }
    public void setTotalTax(Double totalTax) { this.totalTax = totalTax; }
    public Double getTotalCess() { return totalCess; }
    public void setTotalCess(Double totalCess) { this.totalCess = totalCess; }
    public Double getTotalAmount() { return totalAmount; }
    public void setTotalAmount(Double totalAmount) { this.totalAmount = totalAmount; }
    public Double getTcsAmount() { return tcsAmount; }
    public void setTcsAmount(Double tcsAmount) { this.tcsAmount = tcsAmount; }
    public Double getTcsRate() { return tcsRate; }
    public void setTcsRate(Double tcsRate) { this.tcsRate = tcsRate; }
    public Boolean getBillToShipTo() { return billToShipTo; }
    public void setBillToShipTo(Boolean billToShipTo) { this.billToShipTo = billToShipTo; }

    /** True only when the buyer has declared it. Never inferred from the addresses. */
    @Transient
    public boolean isBillToShipTo() { return Boolean.TRUE.equals(billToShipTo); }

    public String getConsigneeName() { return consigneeName; }
    public void setConsigneeName(String consigneeName) { this.consigneeName = consigneeName; }

    public String getConsigneeAddress() { return consigneeAddress; }
    public void setConsigneeAddress(String consigneeAddress) { this.consigneeAddress = consigneeAddress; }
    public String getConsigneeGstin() { return consigneeGstin; }
    public void setConsigneeGstin(String consigneeGstin) { this.consigneeGstin = consigneeGstin; }
    public String getConsigneeStateCode() { return consigneeStateCode; }
    public void setConsigneeStateCode(String consigneeStateCode) { this.consigneeStateCode = consigneeStateCode; }

    public String getBuyerPan() { return buyerPan; }
    public void setBuyerPan(String buyerPan) { this.buyerPan = buyerPan; }

    public String getBuyerEnrolmentNumber() { return buyerEnrolmentNumber; }
    public void setBuyerEnrolmentNumber(String n) { this.buyerEnrolmentNumber = n; }

    public String getPlaceOfSupply() { return placeOfSupply; }
    public void setPlaceOfSupply(String placeOfSupply) { this.placeOfSupply = placeOfSupply; }
    public Boolean getIsInterState() { return isInterState; }
    public void setIsInterState(Boolean isInterState) { this.isInterState = isInterState; }
    public Boolean getUtgstApplied() { return utgstApplied; }
    public void setUtgstApplied(Boolean utgstApplied) { this.utgstApplied = utgstApplied; }
    public String getEwayBillNumber() { return ewayBillNumber; }
    public void setEwayBillNumber(String ewayBillNumber) { this.ewayBillNumber = ewayBillNumber; }
    public LocalDate getEwayBillExpiry() { return ewayBillExpiry; }
    public String getEwayBillStatus() { return ewayBillStatus; }
    public void setEwayBillStatus(String ewayBillStatus) { this.ewayBillStatus = ewayBillStatus; }
    public java.time.LocalDateTime getEwayBillGeneratedAt() { return ewayBillGeneratedAt; }
    public void setEwayBillGeneratedAt(java.time.LocalDateTime t) { this.ewayBillGeneratedAt = t; }
    public void setEwayBillExpiry(LocalDate ewayBillExpiry) { this.ewayBillExpiry = ewayBillExpiry; }
    public String getTransporterName() { return transporterName; }
    public void setTransporterName(String transporterName) { this.transporterName = transporterName; }
    public String getTransporterGstin() { return transporterGstin; }
    public void setTransporterGstin(String transporterGstin) { this.transporterGstin = transporterGstin; }
    public String getTransporterId() { return transporterId; }
    public void setTransporterId(String transporterId) { this.transporterId = transporterId; }
    public String getVehicleNumber() { return vehicleNumber; }
    public void setVehicleNumber(String vehicleNumber) { this.vehicleNumber = vehicleNumber; }
    public String getVehicleType() { return vehicleType; }
    public void setVehicleType(String vehicleType) { this.vehicleType = vehicleType; }
    public String getTransportMode() { return transportMode; }
    public void setTransportMode(String transportMode) { this.transportMode = transportMode; }
    public Double getDistanceKm() { return distanceKm; }
    public void setDistanceKm(Double distanceKm) { this.distanceKm = distanceKm; }
    public LocalDate getJourneyStartDate() { return journeyStartDate; }
    public void setJourneyStartDate(LocalDate journeyStartDate) { this.journeyStartDate = journeyStartDate; }
    public LocalDate getJourneyEndDate() { return journeyEndDate; }
    public void setJourneyEndDate(LocalDate journeyEndDate) { this.journeyEndDate = journeyEndDate; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getInvoiceStatus() { return invoiceStatus; }
    public void setInvoiceStatus(String invoiceStatus) { this.invoiceStatus = invoiceStatus; }
    public String getSyncError() { return syncError; }
    public void setSyncError(String syncError) { this.syncError = syncError; }
    public Integer getSyncAttempts() { return syncAttempts; }
    public void setSyncAttempts(Integer syncAttempts) { this.syncAttempts = syncAttempts; }
    public LocalDateTime getLastSyncAttempt() { return lastSyncAttempt; }
    public void setLastSyncAttempt(LocalDateTime lastSyncAttempt) { this.lastSyncAttempt = lastSyncAttempt; }
    public List<GstInvoiceItem> getItems() { return items; }
    public void setItems(List<GstInvoiceItem> items) { this.items = items; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Boolean getReverseCharge() { return reverseCharge; }
    public void setReverseCharge(Boolean reverseCharge) { this.reverseCharge = reverseCharge; }
    public String getInvoiceCopyType() { return invoiceCopyType; }
    public void setInvoiceCopyType(String invoiceCopyType) { this.invoiceCopyType = invoiceCopyType; }
    public String getSupplyType() { return supplyType; }
    public void setSupplyType(String supplyType) { this.supplyType = supplyType; }
    public String getSellerLegalName() { return sellerLegalName; }
    public void setSellerLegalName(String sellerLegalName) { this.sellerLegalName = sellerLegalName; }
    public String getSellerTradeName() { return sellerTradeName; }
    public void setSellerTradeName(String sellerTradeName) { this.sellerTradeName = sellerTradeName; }
    public String getSellerAddress() { return sellerAddress; }
    public void setSellerAddress(String sellerAddress) { this.sellerAddress = sellerAddress; }
    public Integer getHsnDigits() { return hsnDigits; }
    public void setHsnDigits(Integer hsnDigits) { this.hsnDigits = hsnDigits; }
    public String getInvoiceType() { return invoiceType; }
    public void setInvoiceType(String invoiceType) { this.invoiceType = invoiceType; }
    public Boolean getItcEligible() { return itcEligible; }
    public void setItcEligible(Boolean itcEligible) { this.itcEligible = itcEligible; }
    public Boolean getB2cLarge() { return b2cLarge; }
    public void setB2cLarge(Boolean b2cLarge) { this.b2cLarge = b2cLarge; }
    public Double getDiscountAmount() { return discountAmount; }
    public void setDiscountAmount(Double discountAmount) { this.discountAmount = discountAmount; }
    public Double getDeliveryCharge() { return deliveryCharge; }
    public void setDeliveryCharge(Double deliveryCharge) { this.deliveryCharge = deliveryCharge; }
    public Boolean getEinvoicingRequired() { return einvoicingRequired; }
    public String getEcoGstin() { return ecoGstin; }
    public void setEcoGstin(String ecoGstin) { this.ecoGstin = ecoGstin; }
    public String getIrpDocType() { return irpDocType; }
    public void setIrpDocType(String irpDocType) { this.irpDocType = irpDocType; }
    public String getPrecedingInvoiceNumber() { return precedingInvoiceNumber; }
    public void setPrecedingInvoiceNumber(String n) { this.precedingInvoiceNumber = n; }
    public LocalDate getPrecedingInvoiceDate() { return precedingInvoiceDate; }
    public void setPrecedingInvoiceDate(LocalDate d) { this.precedingInvoiceDate = d; }
    public void setEinvoicingRequired(Boolean einvoicingRequired) { this.einvoicingRequired = einvoicingRequired; }
    public String getTaxComplianceStatus() { return taxComplianceStatus; }
    public void setTaxComplianceStatus(String s) { this.taxComplianceStatus = s; }

    /** True when a line on this invoice was taxed at the fallback rather than a published rate. */
    @Transient
    public boolean usedFallbackRate() { return COMPLIANCE_FALLBACK.equals(taxComplianceStatus); }

    public String getSellerBusinessType() { return sellerBusinessType; }
    public void setSellerBusinessType(String sellerBusinessType) { this.sellerBusinessType = sellerBusinessType; }
    public String getSellerBusinessCategory() { return sellerBusinessCategory; }
    public void setSellerBusinessCategory(String sellerBusinessCategory) { this.sellerBusinessCategory = sellerBusinessCategory; }
    public String getSupplierSignatureImageUrl() { return supplierSignatureImageUrl; }
    public void setSupplierSignatureImageUrl(String url) { this.supplierSignatureImageUrl = url; }
    public String getPaymentMode() { return paymentMode; }
    public void setPaymentMode(String paymentMode) { this.paymentMode = paymentMode; }

    public LocalDate getPaymentDueDate() { return paymentDueDate; }
    public void setPaymentDueDate(LocalDate paymentDueDate) { this.paymentDueDate = paymentDueDate; }

    /** Cash on delivery is the only thing this store sells on credit. */
    @Transient
    public boolean isPayableOnDelivery() {
        return paymentMode != null && paymentMode.toUpperCase().contains("COD");
    }

    public String getSupplierSignature() { return supplierSignature; }
    public void setSupplierSignature(String supplierSignature) { this.supplierSignature = supplierSignature; }
    public String getSignedBy() { return signedBy; }
    public void setSignedBy(String signedBy) { this.signedBy = signedBy; }
    public LocalDate getSignatureDate() { return signatureDate; }
    public void setSignatureDate(LocalDate signatureDate) { this.signatureDate = signatureDate; }
}
