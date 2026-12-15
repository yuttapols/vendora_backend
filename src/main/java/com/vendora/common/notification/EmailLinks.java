package com.vendora.common.notification;

import com.vendora.common.config.VendoraProperties;
import org.springframework.stereotype.Component;

@Component
public class EmailLinks {

    private final String backoffice;
    private final String storefront;

    public EmailLinks(VendoraProperties props) {
        this.backoffice = props.links().backofficeBase();
        this.storefront = props.links().storefrontBase();
    }

    public String verifyEmail(String token) {
        return backoffice + "/verify-email?token=" + token;
    }

    public String acceptInvite(String token) {
        return backoffice + "/accept-invite?token=" + token;
    }

    public String resetStaffPassword(String token) {
        return backoffice + "/reset-password?token=" + token;
    }

    public String resetCustomerPassword(String slug, String token) {
        return storefront + "/s/" + slug + "/reset-password?token=" + token;
    }

    public String order(String slug, String orderToken) {
        return storefront + "/s/" + slug + "/o/" + orderToken;
    }

    // Design ITER5 §5: the online receipt of a bill, opened with the bill's public token.
    public String receipt(String slug, String billToken) {
        return storefront + "/s/" + slug + "/receipt/" + billToken;
    }
}
