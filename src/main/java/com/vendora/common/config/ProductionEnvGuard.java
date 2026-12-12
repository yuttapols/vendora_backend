package com.vendora.common.config;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

// A mismatch would mix production images with test ones, or run production data with relaxed settings;
// a second profile next to prod would do the same, e.g. sit creates the demo accounts.
@Component
public class ProductionEnvGuard implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(ProductionEnvGuard.class);
    private static final String PROD = "prod";

    private final Environment env;

    public ProductionEnvGuard(Environment env) {
        this.env = env;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> profiles = List.of(env.getActiveProfiles());
        String vendoraEnv = env.getProperty("vendora.images.env");
        boolean prodEnv = PROD.equals(vendoraEnv);
        if (prodEnv != profiles.contains(PROD) || (prodEnv && profiles.size() > 1)) {
            String message = "VENDORA_ENV is '" + vendoraEnv + "' but the active profiles are " + profiles
                    + "; production needs VENDORA_ENV=prod and prod as the only profile, elsewhere use neither";
            log.error("Startup blocked: {}", message);
            throw new IllegalStateException(message);
        }
    }
}
