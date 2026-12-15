package io.getskipper.core;

import com.google.api.services.sheets.v4.SheetsScopes;
import io.getskipper.core.credentials.FileCredentials;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SheetsClientScopeTest {

    private static final SkipperConfig CONFIG = SkipperConfig.builder(
            "dummy-spreadsheet-id",
            new FileCredentials("./service-account-skipper-bot.json")).build();

    @Test
    void readOnlyClient_requestsReadonlyScope() {
        assertThat(new SheetsClient(CONFIG, false).scope()).isEqualTo(SheetsScopes.SPREADSHEETS_READONLY);
    }

    @Test
    void writableClient_requestsFullScope() {
        assertThat(new SheetsClient(CONFIG, true).scope()).isEqualTo(SheetsScopes.SPREADSHEETS);
    }

    @Test
    void accessToken_replacesTheServiceAccountKey() throws Exception {
        SkipperConfig noKey = SkipperConfig.builder(
                "dummy-spreadsheet-id", new FileCredentials("./does-not-exist.json")).build();
        var credentials = new SheetsClient(noKey, false).googleCredentials("tok");
        assertThat(((com.google.auth.oauth2.GoogleCredentials) credentials).getAccessToken().getTokenValue())
                .isEqualTo("tok");
    }

    @Test
    void withoutToken_resolvesTheConfiguredCredentials() {
        SkipperConfig noKey = SkipperConfig.builder(
                "dummy-spreadsheet-id", new FileCredentials("./does-not-exist.json")).build();
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> new SheetsClient(noKey, false).googleCredentials(null)).isInstanceOf(Exception.class);
    }
}
