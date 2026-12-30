package com.bankledger.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import com.bankledger.TestLogin;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import tools.jackson.databind.json.JsonMapper;

/** Sends real requests from many threads that all start together. */
class ConcurrencyTest extends PaymentTest {

    private static final String ME = "local-test-user";
    private static final int THREADS = 20;

    @Value("${local.server.port}")
    private int port;
    @Autowired
    private JsonMapper json;

    private final HttpClient http = HttpClient.newHttpClient();

    /** $100 cannot pay out $80 twice. 50 rounds, because one round could pass by luck. */
    @Test
    void onlyOneOfTwoLargeWithdrawalsSucceeds() throws Exception {
        List<String> wrongRounds = new ArrayList<>();
        for (int round = 1; round <= 50; round++) {
            String account = saveAccountOwnedBy(ME);
            deposit(account, 10_000);

            List<Integer> replies = sendTogether(2, List.of(
                    withdrawal(account, 8000), withdrawal(account, 8000)));

            if (!replies.stream().sorted().toList().equals(List.of(201, 422)) || balance(account) != 2000) {
                wrongRounds.add("round " + round + ": replies " + replies + ", balance " + balance(account));
            }
        }
        assertThat(wrongRounds).isEmpty();
    }

    @Test
    void noDepositIsLost() throws Exception {
        String account = saveAccountOwnedBy(ME);

        List<Integer> replies = sendTogether(THREADS,
                Stream.generate(() -> deposit(account)).limit(200).toList());

        assertSoftly(softly -> {
            softly.assertThat(replies).as("replies").containsOnly(201);
            softly.assertThat(balance(account)).as("balance after 200 deposits of $1").isEqualTo(20_000);
        });
    }

    /** The goal of step 4: 1,000 transfers over 20 accounts, 10 times, and nothing is lost. */
    @RepeatedTest(10)
    void thousandTransfersKeepEveryCent() throws Exception {
        List<String> accounts = twentyAccountsWith100Dollars();
        long seed = System.nanoTime();

        List<Integer> replies = sendTogether(THREADS, thousandTransfers(accounts, seed));

        assertSoftly(softly -> {
            softly.assertThat(replies.stream().filter(status -> status != 201 && status != 422).toList())
                    .as("unexpected replies (seed %d)", seed).isEmpty();
            softly.assertThat(replies).as("some transfers succeed").contains(201);
            softly.assertThat(accounts.stream().mapToLong(this::balance).sum())
                    .as("total money (seed %d)", seed).isEqualTo(200_000);
        });
    }

    /** Reconciliation must not raise a false alarm because payments arrive while it is checking. */
    @Test
    void reconciliationIsRightWhileTransfersRun() throws Exception {
        List<HttpRequest> transfers = thousandTransfers(twentyAccountsWith100Dollars(), System.nanoTime());
        HttpRequest reconcile = HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + "/api/v1/admin/reconciliation"))
                .header("Authorization", TestLogin.as("admin")).build();

        CompletableFuture<List<Integer>> running = CompletableFuture.supplyAsync(() -> {
            try {
                return sendTogether(THREADS, transfers);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        List<String> reports = new ArrayList<>();
        while (!running.isDone()) {
            reports.add(http.send(reconcile, HttpResponse.BodyHandlers.ofString()).body());
        }

        assertThat(running.get()).containsOnly(201, 422);
        assertThat(reports).hasSizeGreaterThan(5).allMatch(report -> report.contains("\"balanced\":true"));
    }

    /** The goal of step 5: 50 copies of one request at once move the money once. */
    @RepeatedTest(10)
    void fiftyIdenticalTransfersMoveMoneyOnce() throws Exception {
        String mine = saveAccountOwnedBy(ME);
        String bobs = saveAccountOwnedBy("bob");
        deposit(mine, 10_000);

        // $1 each, so all 50 would succeed if they were not recognised as copies.
        var replies = replies(50, Collections.nCopies(50, transfer(mine, bobs, 100)));

        assertSoftly(softly -> {
            softly.assertThat(replies).as("statuses").extracting(HttpResponse::statusCode).containsOnly(201);
            softly.assertThat(replies.stream().map(reply -> json.readTree(reply.body())).distinct())
                    .as("different replies").hasSize(1);
            softly.assertThat(replies.stream().filter(ConcurrencyTest::isReplay)).as("replays").hasSize(49);
            softly.assertThat(balance(mine)).as("my balance").isEqualTo(9900);
            softly.assertThat(countLines(bobs)).as("transfers").isEqualTo(1);
            softly.assertThat(countAudits("TRANSFER_POSTED", bobs)).as("audit records").isEqualTo(1);
        });
    }

    @Test
    void fiftyIdenticalRefusalsAreDecidedOnce() throws Exception {
        String mine = saveAccountOwnedBy(ME);
        String bobs = saveAccountOwnedBy("bob");

        var replies = replies(50, Collections.nCopies(50, transfer(mine, bobs, 100)));

        assertThat(replies).extracting(HttpResponse::statusCode).containsOnly(422);
        assertThat(replies).allMatch(reply -> reply.body().contains("INSUFFICIENT_FUNDS"));
        assertThat(replies.stream().filter(ConcurrencyTest::isReplay)).hasSize(49);
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'TRANSFER_REJECTED' AND target_id = ?")
                .param(idOf(mine)).query(Long.class).single()).isEqualTo(1);
    }

    private static boolean isReplay(HttpResponse<String> reply) {
        return reply.headers().firstValue("Idempotent-Replayed").isPresent();
    }

    private long countAudits(String action, String number) {
        return jdbc.sql("""
                SELECT count(*) FROM audit_log g JOIN ledger_entries l ON l.journal_entry_id::text = g.target_id
                WHERE g.action = ? AND l.account_id = CAST(? AS uuid)
                """).params(action, idOf(number)).query(Long.class).single();
    }

    private HttpRequest transfer(String from, String to, long cents) {
        return request("transfers", null, """
                {"sourceAccountId": "%s", "destinationAccountNumber": "%s", "amountCents": %d}
                """.formatted(idOf(from), to, cents));
    }

    private List<String> twentyAccountsWith100Dollars() {
        List<String> accounts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            accounts.add(saveAccountOwnedBy(ME));
            deposit(accounts.get(i), 10_000);
        }
        return accounts;
    }

    private List<HttpRequest> thousandTransfers(List<String> accounts, long seed) {
        List<String> ids = accounts.stream().map(this::idOf).toList();
        Random random = new Random(seed);
        List<HttpRequest> transfers = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            int from = random.nextInt(20);
            int to = (from + 1 + random.nextInt(19)) % 20;
            transfers.add(request("transfers", null, """
                    {"sourceAccountId": "%s", "destinationAccountNumber": "%s", "amountCents": %d}
                    """.formatted(ids.get(from), accounts.get(to), 1 + random.nextInt(5000))));
        }
        return transfers;
    }

    private HttpRequest withdrawal(String account, long cents) {
        return request("withdrawals", "teller",
                "{\"accountNumber\": \"%s\", \"amountCents\": %d}".formatted(account, cents));
    }

    private HttpRequest deposit(String account) {
        return request("deposits", "teller",
                "{\"accountNumber\": \"%s\", \"amountCents\": 100}".formatted(account));
    }

    private HttpRequest request(String path, String testUser, String body) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/" + path))
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", newKey())
                .POST(HttpRequest.BodyPublishers.ofString(body));
        request.header("Authorization", TestLogin.as(testUser));
        return request.build();
    }

    /** Sends the requests from several threads that start at the same moment. Returns the HTTP statuses. */
    private List<Integer> sendTogether(int threads, List<HttpRequest> requests) throws Exception {
        return replies(threads, requests).stream().map(HttpResponse::statusCode).toList();
    }

    private List<HttpResponse<String>> replies(int threads, List<HttpRequest> requests) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(threads)) {
            List<Future<HttpResponse<String>>> waiting = new ArrayList<>();
            for (HttpRequest request : requests) {
                Callable<HttpResponse<String>> send = () -> {
                    start.await();
                    return http.send(request, HttpResponse.BodyHandlers.ofString());
                };
                waiting.add(pool.submit(send));
            }
            start.countDown();
            List<HttpResponse<String>> replies = new ArrayList<>();
            for (Future<HttpResponse<String>> reply : waiting) {
                replies.add(reply.get());
            }
            return replies;
        }
    }
}
