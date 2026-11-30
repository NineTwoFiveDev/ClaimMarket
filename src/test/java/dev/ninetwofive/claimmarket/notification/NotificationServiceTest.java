package dev.ninetwofive.claimmarket.notification;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.ninetwofive.claimmarket.model.NoticeType;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

class NotificationServiceTest {

    @Test
    void everyNoticeTypeHasAMessage() throws Exception {
        try (InputStream in = NotificationServiceTest.class.getResourceAsStream("/messages.yml")) {
            YamlDocument messages = YamlDocument.create(in);
            for (NoticeType type : NoticeType.values()) {
                String key = NotificationService.messageKey(type);
                assertTrue(messages.isString(key), () -> type + " uses missing message " + key);
            }
        }
    }
}
