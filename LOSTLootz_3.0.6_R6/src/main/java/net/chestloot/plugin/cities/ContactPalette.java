package net.chestloot.plugin.cities;

import java.util.*;

/** Maintains distinctive native bossbar colors per visible party (or solo player). */
public final class ContactPalette {
    /** Party ID or solo-player ID. Distinguish the namespaces explicitly. */
    public record Group(UUID id, boolean party) {
        public Group { Objects.requireNonNull(id,"group ID"); }
    }
    private final Map<Group,Integer> assigned=new LinkedHashMap<>();

    /** Assignment order is nearest contact first; shared parties use one slot. */
    public Map<Group,Integer> assign(Collection<Group> visible, int colorCount){
        if(colorCount<1)throw new IllegalArgumentException("At least one color required");
        LinkedHashSet<Group> ordered=new LinkedHashSet<>(visible);
        // Retain colors for groups still visible even if their members exchange rank.
        assigned.keySet().retainAll(ordered);
        int[] usage=new int[colorCount];
        for(int color:assigned.values())if(color>=0 && color<colorCount)usage[color]++;
        for(Group group:ordered){
            if(assigned.containsKey(group))continue;
            // With at most six bars and six colors, unrelated groups never collide.
            // Beyond palette capacity, distribute colors as evenly as possible.
            int best=0;
            for(int i=1;i<colorCount;i++)if(usage[i]<usage[best])best=i;
            assigned.put(group,best);usage[best]++;
        }
        return Map.copyOf(assigned);
    }
    public void clear(){assigned.clear();}
}
