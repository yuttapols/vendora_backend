package com.vendora.common.notification;

public enum EmailTemplate {
    VERIFY_EMAIL("verify-email"),
    INVITE("invite"),
    RESET_PASSWORD("reset-password"),
    ORDER_PLACED("order-placed"),
    RECEIPT("receipt");

    private final String file;

    EmailTemplate(String file) {
        this.file = file;
    }

    public String view(String locale) {
        return "email/" + file + "_" + locale;
    }

    public String subjectKey() {
        return "email." + file + ".subject";
    }
}
