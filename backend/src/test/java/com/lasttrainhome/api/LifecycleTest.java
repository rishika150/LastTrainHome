package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.groups.GroupService;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/** Checks expiry, deletion and what the database itself guarantees. */
class LifecycleTest extends ApiTest {

    @Autowired
    private GroupService groups;

    @Test
    void aGroupEndsAfter48Hours() {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        String path = memberPath(group, asha);
        Instant expires = Instant.parse(asha.get(group.path()).body().get("expiresAt").asString());
        Duration left = Duration.between(Instant.now(), expires);
        assertTrue(left.compareTo(Duration.ofHours(48)) <= 0 && left.compareTo(Duration.ofMinutes(48 * 60 - 1)) > 0, left.toString());

        clock.move(Duration.ofHours(48).minusMinutes(1));
        assertEquals(200, asha.get(group.path()).status());
        clock.move(Duration.ofMinutes(1));
        assertEquals(410, asha.get(group.path()).status());
        assertEquals("GROUP_EXPIRED", asha.change("PUT", path, personA(), 2).code());
        assertEquals("GROUP_EXPIRED", asha.post(group.path() + "/recommendations", null).code());
        assertEquals("GROUP_EXPIRED", group.host().change("POST", group.path() + "/close", null, 2).code());
        assertEquals("GROUP_EXPIRED", browser().post(group.path() + "/members", joining(group, personB())).code());
        assertEquals("GROUP_EXPIRED",
                browser().post(group.path() + "/invitation/preview", Map.of("invitation", group.invitation())).code());
    }

    @Test
    void expiredGroupsAreDeletedWithEverythingAboutTheirMembers() {
        Group old = createGroup(75);
        Browser asha = join(old, personA());
        clock.move(Duration.ofHours(24));
        Group recent = createGroup(75);
        join(recent, personA());
        clock.move(Duration.ofHours(24));

        assertTrue(groups.deleteExpired() >= 1);
        assertEquals(0, groups.deleteExpired(), "running it again does nothing");
        assertEquals(0, rows("group_member where group_id", old));
        assertEquals(0, rows("access_grant where group_id", old));
        assertEquals(1, rows("group_member where group_id", recent));
        assertEquals(2, rows("access_grant where group_id", recent));
        assertEquals("NO_ACCESS", asha.get(old.path()).code());
    }

    @Test
    void onlyHashesOfSecretsAreStored() {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        String everything = String.join(" ", sql.queryForList("select g::text from meeting_group g", String.class))
                + String.join(" ", sql.queryForList("select a::text from access_grant a", String.class));

        for (String secret : new String[] {group.invitation(), group.host().credential(), asha.credential()}) {
            assertEquals(43, secret.length());
            assertTrue(!everything.contains(secret));
        }
    }

    /** The application prevents all of these first. The database must refuse them even if it does not. */
    @ParameterizedTest
    @ValueSource(strings = {
        "insert into group_member values (gen_random_uuid(), '%1$s', 9, 'Ninth', 'WEST', 'WEST', 0, 60, 0)",
        "insert into group_member values (gen_random_uuid(), '%1$s', 1, 'Same place', 'WEST', 'WEST', 0, 60, 0)",
        "insert into group_member values (gen_random_uuid(), '%1$s', 2, 'ASHA', 'WEST', 'WEST', 0, 60, 0)",
        "insert into group_member values (gen_random_uuid(), '%1$s', 2, 'Backwards', 'WEST', 'WEST', 60, 60, 0)",
        "insert into group_member values (gen_random_uuid(), '%1$s', 2, 'Too long', 'WEST', 'WEST', 0, 1441, 0)",
        "insert into group_member values (gen_random_uuid(), '%1$s', 2, 'Changes', 'WEST', 'WEST', 0, 60, 4)",
        "insert into group_member values (gen_random_uuid(), gen_random_uuid(), 2, 'No group', 'WEST', 'WEST', 0, 60, 0)",
        "insert into access_grant values (gen_random_uuid(), '%1$s', null, 'HOST', repeat('a', 64), now())",
        "insert into access_grant values (gen_random_uuid(), '%1$s', null, 'MEMBER', repeat('b', 64), now())",
        "insert into access_grant select gen_random_uuid(), '%1$s', id, 'MEMBER', repeat('c', 64), now() from group_member where group_id = '%2$s'",
        "update meeting_group set minimum_minutes = 721 where id = '%1$s'",
        "update meeting_group set buffer_minutes = 11 where id = '%1$s'",
        "update meeting_group set status = 'OTHER' where id = '%1$s'",
        "update meeting_group set expires_at = created_at where id = '%1$s'"})
    void theDatabaseRefusesImpossibleData(String statement) {
        Group group = createGroup(75);
        join(group, personA());
        Group other = createGroup(75);
        join(other, personA());

        assertThrows(DataIntegrityViolationException.class,
                () -> sql.update(statement.formatted(GroupApiTest.id(group), GroupApiTest.id(other))));
    }

    @Test
    void theMigrationIsRecordedAndUsesItsIndexes() {
        assertEquals("1", sql.queryForObject("select version from flyway_schema_history where success order by installed_rank desc limit 1",
                String.class));
        assertTrue(planOf("delete from meeting_group where expires_at <= now()").contains("meeting_group_expires_at"));
        assertTrue(planOf("select * from access_grant where token_hash = 'x' and group_id = '" + UUID.randomUUID() + "'")
                .contains("access_grant_token_hash_key"));
    }

    /** Small tables are normally read whole, so this asks which index would be used if they were not. */
    private String planOf(String statement) {
        return sql.execute((Connection connection) -> {
            try (Statement query = connection.createStatement()) {
                query.execute("set enable_seqscan = off");
                StringBuilder plan = new StringBuilder();
                try (ResultSet rows = query.executeQuery("explain " + statement)) {
                    while (rows.next()) {
                        plan.append(rows.getString(1)).append('\n');
                    }
                }
                query.execute("reset enable_seqscan");
                return plan.toString();
            }
        });
    }

    private int rows(String table, Group group) {
        return sql.queryForObject("select count(*) from " + table + " = ?::uuid", Integer.class, GroupApiTest.id(group));
    }
}
