import net.chestloot.plugin.cities.CityVotes;
import java.io.*;
import java.util.*;
import java.util.logging.*;
public class CityVotingAudit {
  static void must(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
  public static void main(String[] a)throws Exception{
    File f=File.createTempFile("lostlootz-city-test-",".yml");f.delete();
    Logger log=Logger.getLogger("audit");
    CityVotes votes=new CityVotes(f,log);
    CityVotes.CityId city=new CityVotes.CityId(UUID.randomUUID(),45,-9);
    CityVotes.CityId other=new CityVotes.CityId(city.world(),46,-9);
    UUID p1=UUID.randomUUID(),p2=UUID.randomUUID(),p3=UUID.randomUUID();
    must(votes.name(city,"Gullhaven").equals("Gullhaven"),"default name");
    var first=votes.vote(city,"Gullhaven",p1,"Rat Harbor");
    must(first.renamed()&&first.winner().equals("Rat Harbor"),"first winner");
    must(votes.vote(city,"Gullhaven",p2,"New Town").winner().equals("Rat Harbor"),"incumbent wins a tie");
    must(votes.vote(city,"Gullhaven",p3,"New Town").winner().equals("New Town"),"challenger passes");
    must(votes.vote(city,"Gullhaven",p1,"New Town").counts().getOrDefault("Rat Harbor",0)==0,"replace vote, no double vote");
    must(votes.totalVotes(city)==3,"one vote per player");
    must(votes.vote(other,"SeaRattle",p1,"New Port").winner().equals("New Port"),"same player independent second city");
    CityVotes saved=new CityVotes(f,log);
    must(saved.name(city,"Gullhaven").equals("New Town"),"persisted current city name");
    must(saved.totalVotes(city)==3,"persisted individual voter ballots");
    must(saved.totalVotes(other)==1,"persisted multiple city votes");
    must(!CityVotes.validName("§aHacked")&&!CityVotes.validName("VeryVeryVeryVeryVeryVeryVeryVeryVeryVeryLong"),"invalid names rejected");
    System.out.println("CityVotes passed: distinct city identities, rename, incumbent tie, vote replacement, persistence, player isolation, validation");
    f.delete();
  }
}
