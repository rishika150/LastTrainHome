package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;

import com.lasttrainhome.api.Browser.Reply;
import com.lasttrainhome.groups.GroupService;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Makes requests overlap on purpose. A test locks the group itself, waits until the database reports
 * that the requests are blocked behind that lock, and only then lets them continue.
 */
@Timeout(60)
class GroupConcurrencyTest extends ApiTest {

    private final ExecutorService threads = Executors.newCachedThreadPool();

    @Autowired
    private GroupService groups;

    @AfterEach
    void stopThreads() {
        threads.shutdownNow();
    }

    @Test
    void twoPeopleCannotBothTakeTheLastPlace() throws Exception {
        for (int round = 0; round < 5; round++) {
            Group group = createGroup(75);
            for (int i = 1; i <= 7; i++) {
                join(group, with(personA(), "name", "Person " + i));
            }
            List<Reply> replies = together(group,
                    () -> browser().post(group.path() + "/members", joining(group, with(personA(), "name", "First"))),
                    () -> browser().post(group.path() + "/members", joining(group, with(personA(), "name", "Second"))));

            assertEquals(List.of(201, 409), replies.stream().map(Reply::status).sorted().toList());
            assertTrue(replies.stream().anyMatch(reply -> reply.code().equals("GROUP_FULL")));
            assertEquals(8, group.host().get(group.path()).body().get("members").size());
        }
    }

    @Test
    void peopleWhoJoinTogetherBothGetAPlace() throws Exception {
        Group group = createGroup(75);
        List<Reply> replies = together(group,
                () -> browser().post(group.path() + "/members", joining(group, personA())),
                () -> browser().post(group.path() + "/members", joining(group, personB())));

        assertEquals(List.of(201, 201), replies.stream().map(Reply::status).toList());
        assertEquals(3, group.revision(), "each of them advances the revision");
    }

    @Test
    void ofTwoChangesToTheSameRevisionOnlyOneIsSaved() throws Exception {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        Browser bilal = join(group, personB());
        long revision = group.revision();
        String ashasPath = memberPath(group, asha);
        String bilalsPath = memberPath(group, bilal);

        List<Reply> replies = together(group,
                () -> asha.change("PUT", ashasPath, with(personA(), "homeBy", "20:50"), revision),
                () -> bilal.change("PUT", bilalsPath, with(personB(), "homeBy", "21:10"), revision));
        assertEquals(List.of(200, 409), replies.stream().map(Reply::status).sorted().toList());
        assertTrue(replies.stream().anyMatch(reply -> reply.code().equals("STALE_REVISION")));
        assertEquals(revision + 1, group.revision());
    }

    @Test
    void aChangeThatWaitsBehindClosingIsRefused() throws Exception {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        String path = memberPath(group, asha);
        long revision = group.revision();

        List<Reply> replies = together(group,
                () -> group.host().change("POST", group.path() + "/close", null, revision),
                () -> asha.change("PUT", path, with(personA(), "homeBy", "20:50"), revision));
        assertEquals(200, replies.getFirst().status());
        assertEquals("GROUP_CLOSED", replies.getLast().code());
    }

    @Test
    void aMemberRemovedWhileTheirChangeWaitsHasNoAccessAnyMore() throws Exception {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        String path = memberPath(group, asha);
        long revision = group.revision();

        List<Reply> replies = together(group,
                () -> group.host().change("DELETE", path, null, revision),
                () -> asha.change("PUT", path, with(personA(), "homeBy", "20:50"), revision));
        assertEquals(204, replies.getFirst().status());
        assertEquals("NO_ACCESS", replies.getLast().code());
    }

    @Test
    void aGroupThatExpiresWhileAChangeWaitsIsNotChanged() throws Exception {
        Group group = createGroup(75);
        try (Connection lock = lock(group)) {
            Future<Reply> joining = threads.submit(() -> browser().post(group.path() + "/members", joining(group, personA())));
            waitForBlockedRequests(1);
            clock.move(Duration.ofHours(48));
            lock.rollback();
            assertEquals("GROUP_EXPIRED", joining.get().code());
        }
        assertEquals(0, sql.queryForObject("select count(*) from group_member where group_id = ?::uuid",
                Integer.class, GroupApiTest.id(group)));
    }

    @Test
    void deletingExpiredGroupsWaitsForAChangeInProgressAndCanRunTwiceAtOnce() throws Exception {
        Group group = createGroup(75);
        join(group, personA());
        clock.move(Duration.ofHours(48));
        try (Connection lock = lock(group)) {
            Future<Integer> first = threads.submit(groups::deleteExpired);
            Future<Integer> second = threads.submit(groups::deleteExpired);
            waitForBlockedRequests(2);
            lock.rollback();
            assertTrue(first.get() + second.get() >= 1);
        }
        for (String table : List.of("meeting_group where id", "group_member where group_id", "access_grant where group_id")) {
            assertEquals(0, sql.queryForObject("select count(*) from " + table + " = ?::uuid", Integer.class, GroupApiTest.id(group)));
        }
    }

    @Test
    void aPlanIsRefusedWhenTheGroupChangedDuringTheCalculation() throws Exception {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        Browser bilal = join(group, personB());
        String path = memberPath(group, bilal);
        long revision = group.revision();

        Pause pause = pauseTheNextPlan();
        Future<Reply> plan = threads.submit(() -> asha.post(group.path() + "/recommendations", null));
        pause.waitUntilReached();
        assertEquals(0, dataSource.getHikariPoolMXBean().getActiveConnections(), "no database connection is held while planning");
        assertEquals(200, bilal.change("PUT", path, with(personB(), "availableFrom", "18:16"), revision).status());
        pause.end();

        assertEquals(409, plan.get().status());
        assertEquals("STALE_REVISION", plan.get().code());
        Reply again = asha.post(group.path() + "/recommendations", null);
        assertEquals(revision + 1, again.revision());
        assertEquals("LAKE", again.body().get("recommendations").get(0).get("station").get("id").asString());
    }

    @Test
    void aPlanIsRefusedForSomeoneWhoWasRemovedMeanwhile() throws Exception {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        join(group, personB());
        String path = memberPath(group, asha);

        Pause pause = pauseTheNextPlan();
        Future<Reply> plan = threads.submit(() -> asha.post(group.path() + "/recommendations", null));
        pause.waitUntilReached();
        assertEquals(204, group.host().change("DELETE", path, null, group.revision()).status());
        pause.end();
        assertEquals("NO_ACCESS", plan.get().code());
    }

    @Test
    void aPlanKeepsTheTimetableItStartedWith() throws Exception {
        Group group = createGroup(95);
        Browser asha = join(group, personA());
        join(group, personB());
        String before = browser().get("/api/dataset").body().get("version").asString();

        Pause pause = pauseTheNextPlan();
        Future<Reply> plan = threads.submit(() -> asha.post(group.path() + "/recommendations", null));
        pause.waitUntilReached();
        useTimetable(NINE_TRIPS);
        String after = browser().get("/api/dataset").body().get("version").asString();
        pause.end();

        assertEquals(before, plan.get().body().get("dataset").get("version").asString());
        assertEquals(0, plan.get().body().get("noMeeting").get("suggestions").size(), "the ninth trip is not used");
        Reply again = asha.post(group.path() + "/recommendations", null);
        assertEquals(after, again.body().get("dataset").get("version").asString());
        assertEquals(1, again.body().get("noMeeting").get("suggestions").size());
    }

    /** Starts the requests in order behind a lock on the group, and releases them when all are waiting. */
    @SafeVarargs
    private List<Reply> together(Group group, Callable<Reply>... requests) throws Exception {
        try (Connection lock = lock(group)) {
            List<Future<Reply>> replies = new java.util.ArrayList<>();
            for (Callable<Reply> request : requests) {
                replies.add(threads.submit(request));
                waitForBlockedRequests(replies.size());
            }
            lock.rollback();
            return Stream.of(replies.toArray(Future[]::new)).map(GroupConcurrencyTest::result).toList();
        }
    }

    private static Reply result(Future<?> reply) {
        try {
            return (Reply) reply.get();
        } catch (Exception problem) {
            throw new IllegalStateException(problem);
        }
    }

    private Connection lock(Group group) throws SQLException {
        Connection connection = dataSource.getConnection();
        connection.setAutoCommit(false);
        try (PreparedStatement select = connection.prepareStatement("select id from meeting_group where id = ? for update")) {
            select.setObject(1, UUID.fromString(GroupApiTest.id(group)));
            select.executeQuery();
        }
        return connection;
    }

    /** Asks the database until it reports this many transactions waiting for a lock. */
    private void waitForBlockedRequests(int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (sql.queryForObject("select count(*) from pg_stat_activity where wait_event_type = 'Lock' and datname = current_database()",
                Integer.class) < count) {
            assertTrue(System.nanoTime() < deadline, "the requests did not reach the lock");
            LockSupport.parkNanos(1_000_000);
        }
    }

    /** Stops the next plan after it has taken its timetable and before it calculates anything. */
    private Pause pauseTheNextPlan() {
        Pause pause = new Pause(new CountDownLatch(1), new CountDownLatch(1));
        AtomicBoolean waiting = new AtomicBoolean(true);
        doAnswer(call -> {
            TimetableSnapshot snapshot = (TimetableSnapshot) call.callRealMethod();
            if (waiting.compareAndSet(true, false)) {
                pause.reached().countDown();
                assertTrue(pause.ended().await(20, TimeUnit.SECONDS));
            }
            return snapshot;
        }).when(timetables).current();
        return pause;
    }

    private record Pause(CountDownLatch reached, CountDownLatch ended) {

        void waitUntilReached() throws InterruptedException {
            assertTrue(reached.await(20, TimeUnit.SECONDS), "planning did not start");
        }

        void end() {
            ended.countDown();
        }
    }
}
