package fi.otsonip.agentic.app.settings;

import fi.otsonip.agentic.app.auth.KeyVault;
import fi.otsonip.agentic.app.auth.UserStore;
import fi.otsonip.agentic.app.i18n.Messages;
import fi.otsonip.agentic.app.llm.ModelCatalog;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/** Reads and writes one user's model choice and API key. Never returns the key itself. */
@Service
public class SettingsService {

    public record View(String username, String displayName, String role, String mode, String modelId,
                       String keyLast4, long tokens, long turns, List<ModelCatalog.Model> models) {
        public boolean hasKey() {
            return keyLast4 != null && !keyLast4.isBlank();
        }
    }

    private final UserStore users;
    private final KeyVault vault;
    private final ModelCatalog catalog;
    private final Messages messages;

    public SettingsService(UserStore users, KeyVault vault, ModelCatalog catalog, Messages messages) {
        this.messages = messages;
        this.users = users;
        this.vault = vault;
        this.catalog = catalog;
    }

    public View view(String username) {
        UserStore.User user = users.byUsername(username)
                .orElseThrow(() -> new IllegalStateException("no such user: " + username));
        UserStore.Settings s = users.settings(user.id());
        return new View(user.username(), user.displayName(), user.role(),
                s.mode() == null ? "AUTO" : s.mode(), s.modelId(), s.keyLast4(),
                s.tokensUsed(), s.turns(), catalog.freeToolModels());
    }

    public void saveModel(String username, String mode, String modelId) {
        UserStore.User user = require(username);
        UserStore.Settings s = users.settings(user.id());
        String normalizedMode = switch (mode == null ? "AUTO" : mode.toUpperCase()) {
            case "FIXED_FREE", "FIXED_PAID", "AUTO" -> mode.toUpperCase();
            default -> "AUTO";
        };
        String id = "AUTO".equals(normalizedMode) ? null : (modelId == null || modelId.isBlank() ? null : modelId.trim());
        if (!"AUTO".equals(normalizedMode) && id == null) {
            throw new IllegalArgumentException(messages.tHere("settings.error.model"));
        }
        users.saveSettings(new UserStore.Settings(user.id(), normalizedMode, id, s.keyCiphertext(),
                s.keyLast4(), s.keyUpdatedAt(), s.tokensUsed(), s.turns(), s.language()));
    }

    public void saveKey(String username, String key) {
        UserStore.User user = require(username);
        String trimmed = key == null ? "" : key.trim();
        if (trimmed.length() < 20) {
            throw new IllegalArgumentException(messages.tHere("settings.error.key"));
        }
        UserStore.Settings s = users.settings(user.id());
        users.saveSettings(new UserStore.Settings(user.id(), s.mode(), s.modelId(),
                vault.encrypt(user.id(), trimmed), KeyVault.last4(trimmed),
                Instant.now().toString(), s.tokensUsed(), s.turns(), s.language()));
    }

    public void removeKey(String username) {
        UserStore.User user = require(username);
        UserStore.Settings s = users.settings(user.id());
        users.saveSettings(new UserStore.Settings(user.id(), s.mode(), s.modelId(), null, null, null,
                s.tokensUsed(), s.turns(), s.language()));
    }

    /** Validates the stored key against OpenRouter without spending tokens. */
    public String checkKey(String username) {
        UserStore.User user = require(username);
        UserStore.Settings s = users.settings(user.id());
        if (s.keyCiphertext() == null) {
            return "no saved key";
        }
        try {
            String key = vault.decrypt(user.id(), s.keyCiphertext());
            var http = org.springframework.web.client.RestClient.builder()
                    .baseUrl("https://openrouter.ai/api/v1")
                    .defaultHeader("Authorization", "Bearer " + key)
                    .build();
            var node = http.get().uri("/key").retrieve().body(com.fasterxml.jackson.databind.JsonNode.class);
            if (node == null) {
                return messages.tHere("settings.status.empty");
            }
            var data = node.path("data");
            String label = data.path("label").asText("—");
            String limit = data.path("limit").isNull() ? "rajaton" : data.path("limit").asText();
            String remaining = data.path("limit_remaining").isNull() ? "—" : data.path("limit_remaining").asText();
            return messages.tHere("settings.status.ok", label, limit, remaining);
        } catch (org.springframework.web.client.RestClientResponseException e) {
            return messages.tHere("settings.status.rejected", e.getStatusCode(), e.getStatusText());
        } catch (Exception e) {
            return messages.tHere("settings.status.failed", e.getMessage());
        }
    }

    private UserStore.User require(String username) {
        return users.byUsername(username)
                .orElseThrow(() -> new IllegalStateException("no such user: " + username));
    }
}
