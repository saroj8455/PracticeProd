package com.practiceprod.problems.r09;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R09 · OTP codes pile up, expire wrongly and can be brute-forced. 50 users get a code (valid 2 s in the lab,
 * 5 min in real life); an attacker tries 20 wrong codes per user; after the expiry each user enters the right code.
 * Broken: codes in a table, latest code checked without expiry or attempt limit, nothing deletes them.
 * Fixed: one key per code with a TTL, an attempt counter with INCR (max 5), the key deleted on success.
 */
@RestController
@RequestMapping("/api/problems/r09")
public class R09OtpController {

    static final int USERS = 50;
    static final int WRONG_GUESSES = 20;
    static final int MAX_TRIES = 5;
    static final Duration TTL = Duration.ofSeconds(2);

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public R09OtpController(JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        String run = "r09-" + Load.runId();
        Random random = new Random(9);
        List<String> codes = new ArrayList<>();
        for (int u = 0; u < USERS; u++) codes.add(String.format("%06d", random.nextInt(1_000_000)));

        for (int u = 0; u < USERS; u++) issue(m, run, u, codes.get(u));
        AtomicInteger checked = new AtomicInteger(), blocked = new AtomicInteger();
        Load.run(USERS * WRONG_GUESSES, 10, i -> {
            int user = i % USERS;
            String wrong = String.format("%06d", (Integer.parseInt(codes.get(user)) + 1 + i / USERS) % 1_000_000);
            Boolean ok = verify(m, run, user, wrong);
            if (ok == null) blocked.incrementAndGet();
            else checked.incrementAndGet();
        });
        Load.sleep(TTL.toMillis() + 500);   // the codes are now expired
        AtomicInteger acceptedExpired = new AtomicInteger();
        for (int u = 0; u < USERS; u++) if (Boolean.TRUE.equals(verify(m, run, u, codes.get(u)))) acceptedExpired.incrementAndGet();

        long leftBehind;
        if (m == Mode.BROKEN) {
            Long rows = jdbc.queryForObject("select count(*) from lab_r09_otp where run_id = ?", Long.class, run);
            leftBehind = rows == null ? 0 : rows;
        } else {
            leftBehind = 0;
            for (int u = 0; u < USERS; u++) if (Boolean.TRUE.equals(redis.hasKey(codeKey(run, u)))) leftBehind++;
        }
        int total = USERS * WRONG_GUESSES;
        List<LabRun.Metric> metrics = List.of(
                metric("Users with a code", USERS + " (valid " + TTL.toSeconds() + " s in the lab)"),
                metric("Wrong guesses checked", checked.get() + " of " + total),
                metric("Wrong guesses blocked", blocked.get()),
                metric("Expired code still accepted", acceptedExpired.get() + " of " + USERS),
                metric("Left behind", m == Mode.BROKEN ? leftBehind + " rows (until a cleanup job runs)" : leftBehind + " keys (expired by Redis)"));
        boolean ok = acceptedExpired.get() == 0 && blocked.get() > 0 && leftBehind == 0;
        String summary = m == Mode.BROKEN
                ? "Every guess was checked (no limit), all " + acceptedExpired.get() + " expired codes still worked, and the rows stay in the table."
                : "After " + MAX_TRIES + " wrong tries a user is blocked, expired codes are gone (TTL), and nothing is left to clean up.";
        return new LabRun("R09", m.id(), ok, summary, metrics);
    }

    private void issue(Mode m, String run, int user, String code) {
        if (m == Mode.BROKEN) jdbc.update("insert into lab_r09_otp (run_id, user_id, code) values (?, ?, ?)", run, user, code);
        else redis.opsForValue().set(codeKey(run, user), code, TTL);
    }

    /** true = right code, false = wrong code, null = blocked (too many tries) */
    private Boolean verify(Mode m, String run, int user, String code) {
        if (m == Mode.BROKEN) {
            List<String> latest = jdbc.queryForList(
                    "select code from lab_r09_otp where run_id = ? and user_id = ? order by id desc limit 1", String.class, run, user);
            return !latest.isEmpty() && latest.get(0).equals(code);   // bug: no expiry check, no attempt limit
        }
        String triesKey = "lab:r09:tries:" + run + ":" + user;
        Long tries = redis.opsForValue().increment(triesKey);
        if (tries != null && tries == 1) redis.expire(triesKey, TTL);
        if (tries != null && tries > MAX_TRIES) return null;
        String stored = redis.opsForValue().get(codeKey(run, user));
        if (stored != null && stored.equals(code)) {
            redis.delete(List.of(codeKey(run, user), triesKey));   // a code works once
            return true;
        }
        return false;
    }

    private static String codeKey(String run, int user) { return "lab:r09:otp:" + run + ":" + user; }
}
