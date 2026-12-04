package net.chestloot.plugin.party;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.logging.Level;

/** Small native /party roster used by the non-party proximity indicator. */
public final class PartyModule {
    private static final long INVITE_MILLIS=120_000L;
    private record Invitation(UUID group, UUID inviter, long expiresAt) {}
    private final JavaPlugin plugin;
    private final File dataFile;
    private final PartyRoster roster=new PartyRoster();
    private final Map<UUID,Invitation> invites=new HashMap<>();
    private final int maxMembers;

    public PartyModule(JavaPlugin plugin) {
        this.plugin=plugin;
        this.dataFile=new File(plugin.getDataFolder(),"parties.yml");
        this.maxMembers=Math.max(2,Math.min(64,plugin.getConfig().getInt("party.maxMembers",8)));
        load();
    }
    public boolean sameParty(Player a,Player b){return roster.sameParty(a.getUniqueId(),b.getUniqueId());}
    /** Stable persisted group ID; null for unpartied players. */
    public UUID partyId(Player player){
        PartyRoster.Party group=roster.partyOf(player.getUniqueId());
        return group==null?null:group.id();
    }
    private void save(){
        YamlConfiguration y=new YamlConfiguration();
        y.set("version",1);
        for(PartyRoster.Party p:roster.all()){
            String path="parties."+p.id();
            y.set(path+".leader",p.leader().toString());
            y.set(path+".members",p.members().stream().map(UUID::toString).toList());
        }
        try {y.save(dataFile);}catch(IOException ex){plugin.getLogger().log(Level.WARNING,"Could not save party memberships",ex);}
    }
    private void load(){
        if(!dataFile.isFile())return;
        YamlConfiguration y=YamlConfiguration.loadConfiguration(dataFile);
        if(y.getConfigurationSection("parties")==null)return;
        for(String id:y.getConfigurationSection("parties").getKeys(false)){
            try {
                UUID group=UUID.fromString(id);
                UUID leader=UUID.fromString(Objects.requireNonNull(y.getString("parties."+id+".leader")));
                List<UUID> members=new ArrayList<>();
                for(String s:y.getStringList("parties."+id+".members"))members.add(UUID.fromString(s));
                roster.restore(group,leader,members);
            }catch(IllegalArgumentException|NullPointerException ex){
                plugin.getLogger().warning("Skipping invalid saved party "+id+": "+ex.getMessage());
            }
        }
    }
    public void disable(){save();invites.clear();}
    private static void message(Player player,String message){player.sendMessage(ChatColor.GRAY+"["+ChatColor.GREEN+"Party"+ChatColor.GRAY+"] "+ChatColor.RESET+message);}
    private static Player online(String name){return Bukkit.getPlayerExact(name);}
    private static String name(UUID id){
        Player online=Bukkit.getPlayer(id);
        if(online!=null)return online.getName();
        OfflinePlayer offline=Bukkit.getOfflinePlayer(id);
        return offline.getName()!=null?offline.getName():id.toString().substring(0,8);
    }
    private static void announce(PartyRoster.Party party,String msg){
        for(UUID id:party.members()){Player p=Bukkit.getPlayer(id);if(p!=null)message(p,msg);}
    }
    public boolean command(CommandSender sender,String[] args){
        if(!(sender instanceof Player player)){sender.sendMessage("Only players may use /party.");return true;}
        UUID id=player.getUniqueId();
        PartyRoster.Party party=roster.partyOf(id);
        String action=args.length==0?"list":args[0].toLowerCase(Locale.ROOT);
        switch(action){
            case "create" -> {
                if(party!=null){message(player,"You're already in a party.");return true;}
                roster.create(UUID.randomUUID(),id);save();message(player,"Party created. Invite players with /party invite <name>.");
            }
            case "invite" -> {
                if(args.length<2){message(player,"Usage: /party invite <player>");return true;}
                Player target=online(args[1]);
                if(target==null||target.equals(player)){message(player,"That player isn't available.");return true;}
                if(roster.partyOf(target.getUniqueId())!=null){message(player,"That player is already in a party.");return true;}
                if(party!=null&&!party.leader().equals(id)){message(player,"Only the party leader can invite players.");return true;}
                if(party==null){party=roster.create(UUID.randomUUID(),id);save();}
                if(party.members().size()>=maxMembers){message(player,"Your party is full.");return true;}
                invites.put(target.getUniqueId(),new Invitation(party.id(),id,System.currentTimeMillis()+INVITE_MILLIS));
                message(player,"Invited "+target.getName()+".");
                message(target,player.getName()+" invited you. Use /party accept within 2 minutes.");
            }
            case "accept" -> {
                Invitation invite=invites.remove(id);
                if(invite==null||System.currentTimeMillis()>invite.expiresAt()){
                    message(player,"You don't have a current party invitation.");return true;
                }
                PartyRoster.Party dest=roster.partyOf(invite.inviter());
                if(party!=null||dest==null||!dest.id().equals(invite.group())){
                    message(player,"That party invitation is no longer valid.");return true;
                }
                try {roster.add(dest.id(),id,maxMembers);save();announce(dest,player.getName()+" joined the party.");}
                catch(IllegalArgumentException ex){message(player,ex.getMessage());}
            }
            case "decline" -> {invites.remove(id);message(player,"Party invitation declined.");}
            case "leave" -> {
                if(party==null){message(player,"You aren't in a party.");return true;}
                UUID oldGroup=party.id();roster.remove(id);save();message(player,"You left the party.");
                for(PartyRoster.Party other:roster.all())if(other.id().equals(oldGroup)){
                    announce(other,player.getName()+" left the party.");break;
                }
            }
            case "kick" -> {
                if(party==null||!party.leader().equals(id)){message(player,"Only the party leader can kick members.");return true;}
                if(args.length<2){message(player,"Usage: /party kick <member>");return true;}
                UUID target=null;
                for(UUID member:party.members())if(name(member).equalsIgnoreCase(args[1])){target=member;break;}
                if(target==null||target.equals(id)){message(player,"That player isn't a kickable member.");return true;}
                roster.remove(target);save();announce(party,name(target)+" was removed from the party.");
                Player kicked=Bukkit.getPlayer(target);if(kicked!=null)message(kicked,"You were removed from the party.");
            }
            case "disband" -> {
                if(party==null||!party.leader().equals(id)){message(player,"Only the leader may disband a party.");return true;}
                announce(party,"Your party has been disbanded.");roster.disband(party.id());save();
            }
            case "list" -> {
                if(party==null){message(player,"Not in a party. Use /party create or /party invite <name>.");return true;}
                message(player,"Members ("+party.members().size()+"/"+maxMembers+"):");
                for(UUID member:party.members()){
                    boolean online=Bukkit.getPlayer(member)!=null;
                    player.sendMessage((online?ChatColor.GREEN:ChatColor.GRAY)+"  "+name(member)
                            +(party.leader().equals(member)?ChatColor.GOLD+" (leader)":""));
                }
            }
            default -> message(player,"Usage: /party <create|invite|accept|decline|leave|kick|disband|list>");
        }
        return true;
    }
}
