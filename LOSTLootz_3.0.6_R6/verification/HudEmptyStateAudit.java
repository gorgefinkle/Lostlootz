package net.chestloot.plugin.cities;

import org.bukkit.ChatColor;

/** Tests exact HUD titles without loading a Paper world. */
public final class HudEmptyStateAudit {
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    public static void main(String[] args) {
        String alone=CityLimitsModule.outsideTitle(0,"Ravenport",true);
        check(alone.equals(ChatColor.GRAY+"No Nearby Players"+ChatColor.GRAY+"  ·  "+ChatColor.GOLD+"Nearest City: Ravenport"),"No contacts with city");
        check(CityLimitsModule.outsideTitle(0,null,true).equals(ChatColor.GRAY+"No Nearby Players"),"No city registry");
        check(CityLimitsModule.outsideTitle(2,"Harbor",true).equals(ChatColor.GRAY+"Nearby Players"+ChatColor.GRAY+"  ·  2 nearby"+ChatColor.GRAY+"  ·  "+ChatColor.GOLD+"Nearest City: Harbor"),"Two contacts");
        check(CityLimitsModule.outsideTitle(2,"Harbor",false).equals(ChatColor.GRAY+"Nearby Players"+ChatColor.GRAY+"  ·  "+ChatColor.GOLD+"Nearest City: Harbor"),"Optional count");
        check(CityLimitsModule.insideTitle("Ravenport","Inner City",0,true).equals(ChatColor.GOLD+"Ravenport  ·  Inner City"+ChatColor.GRAY+"  ·  No Nearby Players"),"In-city solitude");
        check(CityLimitsModule.insideTitle("Ravenport","Outer City Limits",0,false).equals(ChatColor.GOLD+"Ravenport  ·  Outer City Limits"+ChatColor.GRAY+"  ·  No Nearby Players"),"In-city solitude with count disabled");
        check(CityLimitsModule.insideTitle("Ravenport","Downtown",2,true).equals(ChatColor.GOLD+"Ravenport  ·  Downtown"+ChatColor.GRAY+"  ·  2 nearby"),"In-city contacts with count");
        check(CityLimitsModule.insideTitle("Ravenport","Inner City",2,false).equals(ChatColor.GOLD+"Ravenport  ·  Inner City"),"In-city contacts without count");
        System.out.println("PASS: 8 HUD text/style empty-state checks");
    }
}
