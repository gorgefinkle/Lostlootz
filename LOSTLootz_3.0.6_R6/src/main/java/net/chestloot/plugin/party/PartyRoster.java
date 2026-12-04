package net.chestloot.plugin.party;

import java.util.*;

/** Persistent IDs and membership; free of server APIs so rules are independently testable. */
public final class PartyRoster {
    public static final class Party {
        private final UUID id;
        private UUID leader;
        private final LinkedHashSet<UUID> members;
        private Party(UUID id, UUID leader, Collection<UUID> members) {
            this.id=id;this.leader=leader;this.members=new LinkedHashSet<>(members);
            if (!this.members.contains(leader)) throw new IllegalArgumentException("Leader must be a member");
        }
        public UUID id(){return id;}
        public UUID leader(){return leader;}
        public Set<UUID> members(){return Collections.unmodifiableSet(members);}
    }
    private final Map<UUID,Party> groups = new LinkedHashMap<>();
    private final Map<UUID,UUID> memberships = new HashMap<>();

    public Party partyOf(UUID player) {UUID group=memberships.get(player);return group==null?null:groups.get(group);}
    public boolean sameParty(UUID a,UUID b) {
        UUID x=memberships.get(a);return x!=null&&x.equals(memberships.get(b));
    }
    public Collection<Party> all(){return Collections.unmodifiableCollection(groups.values());}
    public Party create(UUID id,UUID leader){
        if(groups.containsKey(id)||memberships.containsKey(leader))throw new IllegalArgumentException("Already belongs to a party");
        Party party=new Party(id,leader,List.of(leader));groups.put(id,party);memberships.put(leader,id);return party;
    }
    public void restore(UUID id,UUID leader,Collection<UUID> members){
        if(groups.containsKey(id)||members.isEmpty())throw new IllegalArgumentException("Invalid party");
        for(UUID member:members)if(memberships.containsKey(member))throw new IllegalArgumentException("Duplicate membership");
        Party party=new Party(id,leader,members);groups.put(id,party);
        for(UUID member:members)memberships.put(member,id);
    }
    public void add(UUID group,UUID member,int maxMembers) {
        Party party=groups.get(group);
        if(party==null||memberships.containsKey(member)||party.members.size()>=maxMembers)
            throw new IllegalArgumentException("Party is full or player already belongs to a party");
        party.members.add(member);memberships.put(member,group);
    }
    public boolean remove(UUID member){
        Party party=partyOf(member);if(party==null)return false;
        party.members.remove(member);memberships.remove(member);
        if(party.members.isEmpty())groups.remove(party.id);
        else if(party.leader.equals(member))party.leader=party.members.iterator().next();
        return true;
    }
    public boolean disband(UUID group){
        Party party=groups.remove(group);if(party==null)return false;
        for(UUID member:party.members)memberships.remove(member);
        return true;
    }
}
