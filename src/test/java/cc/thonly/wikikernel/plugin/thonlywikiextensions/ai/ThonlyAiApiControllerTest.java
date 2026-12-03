package cc.thonly.wikikernel.plugin.thonlywikiextensions.ai;

import cc.thonly.wikikernel.common.access.AccessAction;
import cc.thonly.wikikernel.common.extension.Viewer;
import cc.thonly.wikikernel.common.service.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ThonlyAiApiControllerTest {
    @Test void everyReviewAndLegacyEndpointRejectsAnonymousOrdinaryAndBlockedUsersBeforeReadingData() {
        var body = new ObjectMapper().createObjectNode().put("year", 2026).put("version", 0).put("text", "untrusted");
        for (Viewer viewer : List.of(Viewer.ANONYMOUS, Viewer.of(2, "普通用户", Set.of("用户")), Viewer.of(3, "被封禁管理员", Set.of("管理员")))) {
            AccessCheck access = new AccessCheck() {
                public boolean can(AccessAction action, String title, Viewer actor) { return actor.inGroup("管理员"); }
                public Optional<String> blockNotice(Viewer actor) { return actor.id() == 3 ? Optional.of("blocked") : Optional.empty(); }
            };
            var controller = new ThonlyAiApiController(null, null, () -> viewer, access);
            for (var response : List.of(controller.config(), controller.saveConfig(Map.of()), controller.organize(body), controller.apply(body),
                    controller.list(2026), controller.create(body), controller.session("private-session"), controller.analyze("private-session", body),
                    controller.review("private-session", body), controller.applySession("private-session", body))) {
                assertEquals(403, response.getStatusCode().value(), viewer.name());
            }
        }
    }
}
