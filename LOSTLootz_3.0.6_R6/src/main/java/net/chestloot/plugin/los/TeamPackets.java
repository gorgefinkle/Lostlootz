package net.chestloot.plugin.los;

import org.bukkit.entity.Player;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Optional;

/** Viewer-only native team packets on Paper 26.2; reflection allows normal Maven API builds.
 * Never touches the server's actual scoreboard or changes other plugins' teams.
 */
final class TeamPackets {
    private static final String BASE="net.minecraft.";
    private TeamPackets(){}
    private static Class<?> type(String name) throws ReflectiveOperationException{return Class.forName(BASE+name);}
    private static Object create(String name,String member,boolean visible,boolean addition){
        try{
            Object team=team(name,member,visible);
            Class<?> packet=type("network.protocol.game.ClientboundSetPlayerTeamPacket");
            return packet.getMethod("createAddOrModifyPacket",type("world.scores.PlayerTeam"),boolean.class).invoke(null,team,addition);
        }catch(ReflectiveOperationException ex){throw new IllegalStateException("LOST team packet mapping is incompatible",ex);}
    }
    static Object create(String teamName,String targetEntry,boolean visible){return create(teamName,targetEntry,visible,true);}
    static Object update(String teamName,String targetEntry,boolean visible){return create(teamName,targetEntry,visible,false);}
    static Object remove(String name){
        try{return type("network.protocol.game.ClientboundSetPlayerTeamPacket").getMethod("createRemovePacket",type("world.scores.PlayerTeam")).invoke(null,team(name,null,true));}
        catch(ReflectiveOperationException ex){throw new IllegalStateException("LOST remove packet mapping incompatible",ex);}
    }
    @SuppressWarnings({"unchecked","rawtypes"})
    private static Object team(String name,String member,boolean visible) throws ReflectiveOperationException {
        Class<?> score=type("world.scores.Scoreboard"),teamClass=type("world.scores.PlayerTeam"),visibilityClass=type("world.scores.Team$Visibility");
        Object isolated=score.getConstructor().newInstance();
        Object team=score.getMethod("addPlayerTeam",String.class).invoke(isolated,name);
        Enum<?> visibility=Enum.valueOf((Class<? extends Enum>)visibilityClass.asSubclass(Enum.class),visible?"ALWAYS":"NEVER");
        teamClass.getMethod("setNameTagVisibility",visibilityClass).invoke(team,visibility);
        if(member!=null)score.getMethod("addPlayerToTeam",String.class,teamClass).invoke(isolated,member,team);
        return team;
    }
    static void send(Player viewer,Object packet){
        try{
            Object handle=viewer.getClass().getMethod("getHandle").invoke(viewer);
            Object connection=handle.getClass().getField("connection").get(handle);
            connection.getClass().getMethod("send",type("network.protocol.Packet")).invoke(connection,packet);
        }catch(ReflectiveOperationException ex){throw new IllegalStateException("Cannot send client-only nametag packet",ex);}
    }
    /** Fail early if Paper changes native packet names, signatures or format. */
    static void checkAvailable(){
        try{
            Object hidden=create("lost_probe","ProbeEntry",false);
            @SuppressWarnings("unchecked") Collection<String> players=(Collection<String>)hidden.getClass().getMethod("getPlayers").invoke(hidden);
            if(!players.contains("ProbeEntry"))throw new IllegalStateException("LOS team has no members");
            Object visible=update("lost_probe","ProbeEntry",true);
            @SuppressWarnings("unchecked") Optional<?> settings=(Optional<?>)visible.getClass().getMethod("getParameters").invoke(visible);
            if(settings.isEmpty())throw new IllegalStateException("LOST update packet missing parameters");
            Object removed=remove("lost_probe");
            if(!"lost_probe".equals(removed.getClass().getMethod("getName").invoke(removed)))throw new IllegalStateException("LOST remove packet has incorrect team");
        }catch(ReflectiveOperationException ex){throw new IllegalStateException("Native scoreboard teams not compatible with this server",ex);}
    }
}
