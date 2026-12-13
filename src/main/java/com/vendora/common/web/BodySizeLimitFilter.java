package com.vendora.common.web;

import com.vendora.common.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

// Doc 08 §6: a body is at most 256 KB, so a few huge requests cannot fill the memory. Uploads have their own limit.
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class BodySizeLimitFilter extends OncePerRequestFilter {

    private static final int MAX_BYTES = 256 * 1024;

    // A 2 MB slip plus the multipart headers; deploy/Caddyfile has the same limit.
    private static final long MAX_SLIP_REQUEST_BYTES = 2_250_000;

    // The only routes that read multipart bodies. A path written in another way gets a 415.
    private static final Pattern SLIP_UPLOAD =
            Pattern.compile("/api/v1/public/shops/[^/]+/bills/[^/]+/payments/[^/]+/slip");
    private static final Pattern ADMIN_UPLOAD =
            Pattern.compile("/api/v1/admin/(settings/logo|catalog/products/[^/]+/image)");

    public static class BodyTooLargeException extends IOException {
        BodyTooLargeException() {
            super("Request body is over " + MAX_BYTES + " bytes");
        }
    }

    private final ApiErrorWriter writer;

    public BodySizeLimitFilter(ApiErrorWriter writer) {
        this.writer = writer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String type = request.getContentType();
        if (type != null && type.regionMatches(true, 0, "multipart/", 0, 10)) {
            upload(request, response, chain);
        } else if (request.getContentLengthLong() > MAX_BYTES) {
            writer.writeSystem(response, HttpStatus.CONTENT_TOO_LARGE);
        } else {
            chain.doFilter(new LimitedRequest(request), response);
        }
    }

    private void upload(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean slip = SLIP_UPLOAD.matcher(path).matches();
        if (!slip && !ADMIN_UPLOAD.matcher(path).matches()) {
            writer.writeSystem(response, HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        } else if (slip && request.getContentLengthLong() > MAX_SLIP_REQUEST_BYTES) {
            writer.writeBusiness(response, ErrorCode.FILE_TOO_LARGE);
        } else {
            chain.doFilter(request, response);
        }
    }

    // Chunked requests do not announce their size.
    private static final class LimitedRequest extends HttpServletRequestWrapper {

        private ServletInputStream limited;

        LimitedRequest(HttpServletRequest request) {
            super(request);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (limited == null) {
                limited = new LimitedStream(super.getInputStream());
            }
            return limited;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }

    private static final class LimitedStream extends ServletInputStream {

        private final ServletInputStream source;
        private long count;

        LimitedStream(ServletInputStream source) {
            this.source = source;
        }

        @Override
        public int read() throws IOException {
            int b = source.read();
            add(b < 0 ? 0 : 1);
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = source.read(buffer, offset, length);
            add(Math.max(n, 0));
            return n;
        }

        private void add(int n) throws IOException {
            count += n;
            if (count > MAX_BYTES) {
                throw new BodyTooLargeException();
            }
        }

        @Override
        public boolean isFinished() {
            return source.isFinished();
        }

        @Override
        public boolean isReady() {
            return source.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            source.setReadListener(listener);
        }
    }
}
