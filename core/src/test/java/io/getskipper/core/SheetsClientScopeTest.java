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
}
