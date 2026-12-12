package com.vendora.common.i18n;

import com.vendora.common.response.ApiResponse;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

// Frontend loads error/validation/warning/success texts from here.
@RestController
@RequestMapping("/api/v1/public/messages")
public class PublicMessagesController {

    public record PublicMessages(long version, String locale, Map<String, String> messages) {}

    private final DbMessageSource messageSource;

    public PublicMessagesController(DbMessageSource messageSource) {
        this.messageSource = messageSource;
    }

    @GetMapping
    @PreAuthorize("permitAll()")
    public ResponseEntity<ApiResponse<PublicMessages>> messages(
            @RequestParam(required = false) String locale, WebRequest request) {
        Locale resolved = SupportedLocales.isSupported(locale)
                ? SupportedLocales.fromTag(locale)
                : SupportedLocales.normalize(LocaleContextHolder.getLocale());
        long version = messageSource.version();
        String etag = "\"v" + version + "-" + resolved.getLanguage() + "\"";
        if (request.checkNotModified(etag)) {
            return null;
        }
        PublicMessages body =
                new PublicMessages(version, resolved.getLanguage(), messageSource.publicMessages(resolved));
        return ResponseEntity.ok().eTag(etag).body(ApiResponse.success(body));
    }
}
