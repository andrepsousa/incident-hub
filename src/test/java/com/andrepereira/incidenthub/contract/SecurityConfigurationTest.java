package com.andrepereira.incidenthub.contract;

import com.andrepereira.incidenthub.security.SecurityUsersProperties;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import java.util.Properties;
import static org.junit.jupiter.api.Assertions.*;

class SecurityConfigurationTest {
    @Test
    void acceptsTestBcryptFixtureAndRedactsItFromToString() throws Exception {
        var properties = new Properties();
        try (var input = new ClassPathResource("application-test.properties").getInputStream()) { properties.load(input); }
        var hash = properties.getProperty("app.security.operator.password-hash");
        var account = new SecurityUsersProperties.Account("operator-test", hash);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertTrue(factory.getValidator().validate(new SecurityUsersProperties(account, new SecurityUsersProperties.Account("viewer-test", hash))).isEmpty());
        }
        assertFalse(account.toString().contains(hash));
    }

    @Test
    void rejectsAbsentAccountInvalidUserAndUnencodedPassword() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertFalse(validator.validate(new SecurityUsersProperties(null, null)).isEmpty());
            assertFalse(validator.validate(new SecurityUsersProperties(new SecurityUsersProperties.Account("bad:user", "plaintext"), null)).isEmpty());
        }
    }
    @Test
    void rejectsDuplicateAccountsEvenWhenCaseDiffers() throws Exception {
        var properties = new Properties();
        try (var input = new ClassPathResource("application-test.properties").getInputStream()) { properties.load(input); }
        var hash = properties.getProperty("app.security.operator.password-hash");
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var users = new SecurityUsersProperties(new SecurityUsersProperties.Account("Andre", hash),
                    new SecurityUsersProperties.Account("andre", hash));
            assertFalse(factory.getValidator().validate(users).isEmpty());
        }
    }

}
