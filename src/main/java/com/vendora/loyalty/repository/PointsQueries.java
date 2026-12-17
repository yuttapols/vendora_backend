package com.vendora.loyalty.repository;

import com.vendora.loyalty.model.Member;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// The balance in customers, changed with plain SQL so two transactions never overwrite each other's balance (design
// ITER6 §4, §5.1). The Customer entity maps points_balance as updatable = false for the same reason. company_id is
// in every statement: @TenantId does not apply here.
@Repository
public class PointsQueries {

    // The balance and status of a customer, under a row lock that is held until commit.
    public record Locked(int balance, boolean active) {}

    private final JdbcClient jdbc;

    public PointsQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Locked> lock(long cid, long customerId) {
        return jdbc.sql("""
                        SELECT points_balance, status FROM customers
                         WHERE company_id = :cid AND id = :id
                           FOR UPDATE
                        """)
                .param("cid", cid)
                .param("id", customerId)
                .query((rs, n) -> new Locked(rs.getInt("points_balance"), "ACTIVE".equals(rs.getString("status"))))
                .optional();
    }

    // Adds points to an ACTIVE member. Empty when the member is not found or DISABLED (design ITER6 A7).
    public Optional<Integer> addToActive(long cid, long customerId, int points) {
        return jdbc.sql("""
                        UPDATE customers SET points_balance = points_balance + :p, updated_at = now()
                         WHERE company_id = :cid AND id = :id AND status = 'ACTIVE'
                        RETURNING points_balance
                        """)
                .param("p", points)
                .param("cid", cid)
                .param("id", customerId)
                .query(Integer.class)
                .optional();
    }

    // Takes points off an ACTIVE member only if the balance covers them, in one statement, so two redeems of the
    // same member cannot both pass a check made before (design §5.5). Empty: not enough points, or not ACTIVE.
    public Optional<Integer> takeFromActive(long cid, long customerId, int points) {
        return jdbc.sql("""
                        UPDATE customers SET points_balance = points_balance - :p, updated_at = now()
                         WHERE company_id = :cid AND id = :id AND points_balance >= :p AND status = 'ACTIVE'
                        RETURNING points_balance
                        """)
                .param("p", points)
                .param("cid", cid)
                .param("id", customerId)
                .query(Integer.class)
                .optional();
    }

    // Any status: points that go back to a member or are taken back do not depend on the account being open. The
    // CHECK points_balance >= 0 is the last guard; callers lock the row first and never go below 0.
    public Optional<Integer> change(long cid, long customerId, int points) {
        return jdbc.sql("""
                        UPDATE customers SET points_balance = points_balance + :p, updated_at = now()
                         WHERE company_id = :cid AND id = :id
                        RETURNING points_balance
                        """)
                .param("p", points)
                .param("cid", cid)
                .param("id", customerId)
                .query(Integer.class)
                .optional();
    }

    // Read with SQL, so it sees a balance changed earlier in the same transaction.
    public Optional<Member> member(long cid, long customerId) {
        return jdbc.sql("""
                        SELECT id, display_name, phone, status, points_balance FROM customers
                         WHERE company_id = :cid AND id = :id
                        """)
                .param("cid", cid)
                .param("id", customerId)
                .query((rs, n) -> new Member(
                        rs.getLong("id"),
                        rs.getString("display_name"),
                        rs.getString("phone"),
                        "ACTIVE".equals(rs.getString("status")),
                        rs.getInt("points_balance")))
                .optional();
    }
}
