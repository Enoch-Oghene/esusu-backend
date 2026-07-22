package com.esusu.backend.savedcard;

import com.esusu.backend.common.BaseEntity;
import com.esusu.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * A tokenized card belonging to a user. Never persists PAN/CVV/expiry
 * beyond what Monnify returns — the token itself is all that's needed
 * to charge the card again, and Monnify has PCI-DSS certification we
 * don't want to inherit.
 */
@Entity
@Table(name = "saved_cards")
public class SavedCard extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "monnify_card_token", nullable = false, length = 255)
    private String monnifyCardToken;

    @Column(name = "last4", nullable = false, length = 4)
    private String last4;

    @Column(name = "card_type", length = 32)
    private String cardType;

    @Column(name = "bank_name", length = 100)
    private String bankName;

    @Column(name = "holder_name", length = 100)
    private String holderName;

    @Column(name = "exp_month", length = 2)
    private String expMonth;

    @Column(name = "exp_year", length = 4)
    private String expYear;

    @Column(name = "source_transaction_reference", length = 255)
    private String sourceTransactionReference;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public String getMonnifyCardToken() { return monnifyCardToken; }
    public void setMonnifyCardToken(String monnifyCardToken) { this.monnifyCardToken = monnifyCardToken; }

    public String getLast4() { return last4; }
    public void setLast4(String last4) { this.last4 = last4; }

    public String getCardType() { return cardType; }
    public void setCardType(String cardType) { this.cardType = cardType; }

    public String getBankName() { return bankName; }
    public void setBankName(String bankName) { this.bankName = bankName; }

    public String getHolderName() { return holderName; }
    public void setHolderName(String holderName) { this.holderName = holderName; }

    public String getExpMonth() { return expMonth; }
    public void setExpMonth(String expMonth) { this.expMonth = expMonth; }

    public String getExpYear() { return expYear; }
    public void setExpYear(String expYear) { this.expYear = expYear; }

    public String getSourceTransactionReference() { return sourceTransactionReference; }
    public void setSourceTransactionReference(String sourceTransactionReference) { this.sourceTransactionReference = sourceTransactionReference; }

    public boolean isDefault() { return isDefault; }
    public void setDefault(boolean aDefault) { isDefault = aDefault; }

    public Instant getDeletedAt() { return deletedAt; }
    public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }

    public long getVersion() { return version; }
}
