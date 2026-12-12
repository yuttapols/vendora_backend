package com.vendora.company.entity;

import com.vendora.company.dto.PaymentSettingsDto;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// Keyed by company, so there is no @TenantId: always load it by the caller's companyId.
@Entity
@Table(name = "company_payment_settings")
@EntityListeners(AuditingEntityListener.class)
public class CompanyPaymentSettings {

    @Id
    @Column(name = "company_id")
    private Long companyId;

    @Column(name = "cash_enabled", nullable = false)
    private boolean cashEnabled;

    @Column(name = "promptpay_enabled", nullable = false)
    private boolean promptpayEnabled;

    @Column(name = "promptpay_id", length = 13)
    private String promptpayId;

    @Column(name = "promptpay_account_name", length = 120)
    private String promptpayAccountName;

    @Column(name = "bank_transfer_enabled", nullable = false)
    private boolean bankTransferEnabled;

    @Column(name = "bank_code", length = 10)
    private String bankCode;

    @Column(name = "bank_name", length = 100)
    private String bankName;

    @Column(name = "bank_account_name", length = 120)
    private String bankAccountName;

    @Column(name = "bank_account_no", length = 20)
    private String bankAccountNo;

    @Column(name = "slip_upload_enabled", nullable = false)
    private boolean slipUploadEnabled;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CompanyPaymentSettings() {}

    public void apply(PaymentSettingsDto dto) {
        cashEnabled = dto.cashEnabled();
        promptpayEnabled = dto.promptpayEnabled();
        promptpayId = dto.promptpayId();
        promptpayAccountName = dto.promptpayAccountName();
        bankTransferEnabled = dto.bankTransferEnabled();
        bankCode = dto.bankCode();
        bankName = dto.bankName();
        bankAccountName = dto.bankAccountName();
        bankAccountNo = dto.bankAccountNo();
        slipUploadEnabled = dto.slipUploadEnabled();
    }

    public boolean isCashEnabled() {
        return cashEnabled;
    }

    public boolean isPromptpayEnabled() {
        return promptpayEnabled;
    }

    public String getPromptpayId() {
        return promptpayId;
    }

    public String getPromptpayAccountName() {
        return promptpayAccountName;
    }

    public boolean isBankTransferEnabled() {
        return bankTransferEnabled;
    }

    public String getBankCode() {
        return bankCode;
    }

    public String getBankName() {
        return bankName;
    }

    public String getBankAccountName() {
        return bankAccountName;
    }

    public String getBankAccountNo() {
        return bankAccountNo;
    }

    public boolean isSlipUploadEnabled() {
        return slipUploadEnabled;
    }
}
