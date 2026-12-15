package fr.wapiticraft.settlers.domain;

import java.util.ArrayList;
import java.util.List;

class CampaignCheck {
    public static void main(String[] args) {
        var chunk = new FoundingCampaign();
        assert chunk.place(1, 100);
        assert chunk.place(2, 110);
        assert !chunk.place(1, 115);
        assert chunk.active(110).orElseThrow() == 1;
        assert chunk.canArrive(1, 100);
        assert !chunk.canArrive(2, 110);
        chunk.recordArrival(100);
        assert !chunk.canArrive(1, 100);
        assert chunk.canArrive(1, 129);
        assert !chunk.expired(1, 129);
        assert chunk.expired(1, 130);
        assert !chunk.expired(2, 130);
        assert chunk.active(130).orElseThrow() == 2;
        assert chunk.canArrive(2, 130);
        chunk.recordArrival(130);
        assert !chunk.canArrive(2, 130);
        assert !chunk.canArrive(1, 129); // no repeated arrivals if the clock goes back
        assert chunk.active(140).isEmpty();
        assert chunk.expired(2, 140);
        assert chunk.remove(1) && chunk.remove(2);
        assert chunk.place(1, 140) && chunk.canArrive(1, 140);
        chunk.recordArrival(140);
        assert chunk.remove(1) && chunk.place(2, 140) && !chunk.canArrive(2, 140);
        assert chunk.place(3, 140) && chunk.active(141).orElseThrow() == 2;
        var restored = new FoundingCampaign();
        chunk.flags().forEach(restored::place);
        restored.recordArrival(chunk.lastArrivalDay());
        assert new ArrayList<>(restored.flags().keySet()).equals(List.of(2L, 3L));
        assert !restored.canArrive(2, 140) && restored.canArrive(2, 141);
        assert restored.active(170).isEmpty();
        var adjacentChunk = new FoundingCampaign();
        assert adjacentChunk.place(16, 140) && adjacentChunk.canArrive(16, 140);
        System.out.println("25 campaign assertions passed");
    }
}
