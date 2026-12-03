package cc.thonly.wikikernel.plugin.thonlywikiextensions.ai;

import cc.thonly.wikikernel.common.ai.AiImage;
import cc.thonly.wikikernel.common.extension.Viewer;
import cc.thonly.wikikernel.common.service.*;
import cc.thonly.wikikernel.plugin.thonlywikiextensions.service.ActivityStore;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.*;
import tools.jackson.databind.node.*;
import java.sql.*;
import java.util.*;
import java.util.function.Supplier;
import static org.junit.jupiter.api.Assertions.*;

class ActivityAiSessionsTest {
    private static final Viewer ADMIN = Viewer.of(1, "审核员", Set.of("管理员"));
    private static final String PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9i8AAAAASUVORK5CYII=";

    @Test void approvalsGateEveryCrudTypeAndPersistWithHistoryWithoutReplaying() throws Exception {
        try (var f = new Fixture()) {
            long first = f.add("旧活动甲"), second = f.add("旧活动乙");
            f.client.reply = "{\"operations\":[{\"type\":\"create\",\"category\":\"tho\",\"name\":\"新活动\"},"
                    + "{\"type\":\"update\",\"id\":" + first + ",\"status\":\"定档\"},"
                    + "{\"type\":\"delete\",\"id\":" + second + "},{\"type\":\"query\",\"name\":\"活动\"}]}";
            var s = f.analyze(f.sessions.create(ADMIN, 2026), "新增、修改、删除并查询", List.of());
            assertEquals(4, s.path("proposals").size());
            for (JsonNode p : s.path("proposals")) assertFalse(p.path("approved").asBoolean());
            var noApproval = f.sessions.apply(ADMIN, s.path("id").asText(), s.path("version").asLong());
            assertEquals(2, f.store.list(2026).size()); assertEquals(2, f.revisions());
            s = f.review(noApproval, 0, 1, 2, 3);
            s = f.sessions.apply(ADMIN, s.path("id").asText(), s.path("version").asLong());
            assertEquals(2, f.store.list(2026).size()); assertEquals(5, f.revisions()); // Query writes no activity revision.
            assertEquals(2, s.path("proposals").get(3).path("results").size());
            long version = s.path("version").asLong(); String id = s.path("id").asText();
            assertThrows(ActivityAiSessions.Conflict.class, () -> f.sessions.apply(ADMIN, id, version - 1));
            f.sessions.apply(ADMIN, id, version); assertEquals(5, f.revisions());
            var reopened = new ActivityAiSessions(f.db, f.mapper, f.store, f.client, f.config).get(id);
            assertEquals("applied", reopened.path("proposals").get(0).path("state").asText());
            assertTrue(reopened.path("proposals").get(0).path("resultId").asLong() > 0);
            assertTrue(reopened.path("audit").size() >= 10);
            assertEquals(5, f.db.query("SELECT * FROM test_activity_log").size());
        }
    }

    @Test void followUpsKeepImagesManualEditsRejectionsAndAppliedResultsAndInvalidateChangedApprovals() throws Exception {
        try (var f = new Fixture()) {
            f.client.reply = "{\"operations\":[{\"type\":\"create\",\"category\":\"tho\",\"name\":\"测试活动\",\"region\":\"上海\",\"status\":\"计划\"},"
                    + "{\"type\":\"query\",\"name\":\"否决项\"}]}";
            var image = new AiImage("image/png", PNG);
            var s = f.analyze(f.sessions.create(ADMIN, 2026), "第一张海报", List.of(image));
            String key = s.path("proposals").get(0).path("key").asText();
            var decisions = f.mapper.createArrayNode();
            decisions.addObject().put("key", key).put("revision", 1).put("approved", true)
                    .putObject("fields").put("region", "人工地区");
            decisions.addObject().put("key", s.path("proposals").get(1).path("key").asText()).put("revision", 1).put("rejected", true);
            s = f.sessions.review(ADMIN, s.path("id").asText(), s.path("version").asLong(), decisions);
            f.client.reply = "{\"operations\":[{\"key\":\"" + key + "\",\"type\":\"create\",\"category\":\"tho\",\"name\":\"测试活动\",\"region\":\"模型地区\",\"status\":\"定档\"}]}";
            s = f.analyze(s, "改为定档，地区沿用人工修订", List.of());
            assertEquals(1, f.client.images.size()); assertTrue(f.client.prompt.contains("第一张海报"));
            assertTrue(f.client.prompt.contains("人工地区")); assertTrue(f.client.prompt.contains("rejected"));
            assertFalse(f.client.prompt.contains(PNG)); // Binary stays in image parts.
            assertEquals(key, s.path("proposals").get(0).path("key").asText());
            assertEquals("人工地区", s.path("proposals").get(0).path("fields").path("region").asText());
            assertFalse(s.path("proposals").get(0).path("approved").asBoolean());
            assertEquals("rejected", s.path("proposals").get(1).path("state").asText());
            s = f.review(s, 0); s = f.sessions.apply(ADMIN, s.path("id").asText(), s.path("version").asLong());
            long result = s.path("proposals").get(0).path("resultId").asLong();
            f.client.reply = "{\"operations\":[{\"type\":\"update\",\"id\":" + result + ",\"status\":\"已取消\"}]}";
            s = f.analyze(s, "刚才新增的活动取消了", List.of());
            assertTrue(f.client.prompt.contains("resultId"));
            assertEquals(3, s.path("proposals").size());
            assertEquals("applied", s.path("proposals").get(0).path("state").asText());
            assertEquals("pending", s.path("proposals").get(2).path("state").asText());
            assertEquals(1, f.store.list(2026).size());
        }
    }

    @Test void outsideEditsCannotBeOverwrittenAndReviewVersionsCannotBeReused() throws Exception {
        try (var f = new Fixture()) {
            long target = f.add("并发活动");
            f.client.reply = "{\"operations\":[{\"type\":\"update\",\"id\":" + target + ",\"status\":\"定档\"}]}";
            var s = f.analyze(f.sessions.create(ADMIN, 2026), "修正状态", List.of());
            long stale = s.path("version").asLong(); String id = s.path("id").asText();
            s = f.review(s, 0);
            assertThrows(ActivityAiSessions.Conflict.class, () -> f.sessions.review(ADMIN, id, stale, f.mapper.createArrayNode()));
            f.store.update(ADMIN, 2026, target, "tho", "外部修改", "并发活动", "", "", "", "手动编辑");
            s = f.sessions.apply(ADMIN, id, s.path("version").asLong());
            assertEquals("conflict", s.path("proposals").get(0).path("state").asText());
            assertFalse(s.path("proposals").get(0).path("approved").asBoolean());
            assertEquals("外部修改", f.store.list(2026).get(0).get("status"));
            assertEquals(2, f.revisions());
        }
    }

    @Test void failedAnalysisIsAuditedAndDoesNotDiscardPreviousReviewAndDisabledImagesAreRejected() throws Exception {
        try (var f = new Fixture()) {
            f.client.reply = "{\"operations\":[{\"type\":\"create\",\"category\":\"tho\",\"name\":\"保留活动\"}]}";
            var s = f.review(f.analyze(f.sessions.create(ADMIN, 2026), "文案", List.of()), 0);
            f.client.reply = "{\"operations\":[{\"type\":\"create\",\"category\":\"tho\",\"name\":\"部分结果\"},{\"type\":\"invalid\"}]}";
            s = f.analyze(s, "错误分析", List.of());
            assertEquals("FAILED", s.path("turns").get(1).path("outcome").asText());
            assertEquals(1, s.path("proposals").size()); assertTrue(s.path("proposals").get(0).path("approved").asBoolean());
            String id = s.path("id").asText(); long version = s.path("version").asLong(); f.imagesEnabled = false;
            assertThrows(IllegalArgumentException.class, () -> f.sessions.analyze(ADMIN, id, version, "", List.of(new AiImage("image/png", PNG))));
            assertEquals(version, f.sessions.get(id).path("version").asLong());
        }
    }

    static final class FakeClient extends ThonlyAiClient {
        String reply, prompt; List<AiImage> images;
        FakeClient() { super(null, null); }
        @Override public String analyze(String system, String prompt, List<AiImage> images) {
            this.prompt = prompt; this.images = images; return reply;
        }
    }
    static final class Fixture implements AutoCloseable {
        final Database db = new Database(); final ObjectMapper mapper = new ObjectMapper();
        final ActivityStore store = new ActivityStore(); final FakeClient client = new FakeClient(); boolean imagesEnabled = true;
        final ThonlyAiConfig config = new ThonlyAiConfig(null, null, null) {
            public Settings settings() { return new Settings(true, "AI", "core-ai:activity", "model", true, false); }
            public boolean supportsImages() { return imagesEnabled; }
        };
        final ActivityAiSessions sessions;
        Fixture() throws Exception {
            set(store, "db", db);
            set(store, "logWriter", (LogWriter) (type, actor, target, user, detail) -> db.update("INSERT INTO test_activity_log VALUES (?)", detail));
            db.update("CREATE TABLE test_activity_log (detail TEXT)");
            db.update("CREATE TABLE thonly_activity_revision (id INTEGER PRIMARY KEY, \"year\" INTEGER, activity_id INTEGER, action TEXT,"
                    + "category TEXT, status TEXT, name TEXT, region TEXT, date TEXT, qq TEXT, revision_user TEXT, comment TEXT, created_at TEXT)");
            sessions = new ActivityAiSessions(db, mapper, store, client, config); sessions.bootstrap();
        }
        long add(String name) { return store.add(ADMIN, 2026, "tho", "计划", name, "", "", "", "fixture"); }
        long revisions() { return db.query("SELECT id FROM thonly_activity_revision").size(); }
        ObjectNode analyze(ObjectNode s, String text, List<AiImage> images) {
            return sessions.analyze(ADMIN, s.path("id").asText(), s.path("version").asLong(), text, images);
        }
        ObjectNode review(ObjectNode s, int... indices) {
            ArrayNode decisions = mapper.createArrayNode();
            for (int i : indices) { JsonNode p = s.path("proposals").get(i);
                decisions.addObject().put("key", p.path("key").asText()).put("revision", p.path("revision").asInt()).put("approved", true); }
            return sessions.review(ADMIN, s.path("id").asText(), s.path("version").asLong(), decisions);
        }
        public void close() throws Exception { db.close(); }
    }
    private static void set(Object target, String fieldName, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(fieldName); field.setAccessible(true); field.set(target, value);
    }
    static final class Database implements PluginDatabase, AutoCloseable {
        final Connection connection = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID());
        Database() throws SQLException { }
        public String databaseProductName() { return "H2"; }
        public List<String> tableNames() { return List.of(); }
        PreparedStatement statement(String sql, Object... args) throws SQLException {
            var statement = connection.prepareStatement(sql); for (int i=0;i<args.length;i++) statement.setObject(i+1,args[i]); return statement;
        }
        public int update(String sql, Object... args) { try (var s=statement(sql,args)) { return s.executeUpdate(); } catch(SQLException e) { throw new IllegalStateException(e); } }
        public List<DbRow> query(String sql, Object... args) {
            try (var s=statement(sql,args); var rows=s.executeQuery()) {
                List<DbRow> result = new ArrayList<>(); var meta=rows.getMetaData();
                while(rows.next()) { Map<String,Object> map=new LinkedHashMap<>(); for(int i=1;i<=meta.getColumnCount();i++) map.put(meta.getColumnLabel(i),rows.getObject(i)); result.add(new DbRow(map)); }
                return result;
            } catch(SQLException e) { throw new IllegalStateException(e); }
        }
        public Optional<DbRow> queryOne(String sql,Object... args) { return query(sql,args).stream().findFirst(); }
        public long insert(String sql,Object... args) { throw new UnsupportedOperationException(); }
        public <T> T transaction(Supplier<T> work) {
            try {
                if (!connection.getAutoCommit()) return work.get();
                connection.setAutoCommit(false);
                try { T result=work.get(); connection.commit(); return result; }
                catch(RuntimeException e) { connection.rollback(); throw e; }
                finally { connection.setAutoCommit(true); }
            } catch(SQLException e) { throw new IllegalStateException(e); }
        }
        public void close() throws SQLException { connection.close(); }
    }
}
