package vn.daga;

import java.util.UUID;

public final class Bet {
    public final UUID player;
    public final int side;
    public long amount;

    public Bet(UUID player, int side, long amount) {
        this.player = player;
        this.side = side;
        this.amount = amount;
    }
}
