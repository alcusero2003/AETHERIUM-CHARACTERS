package com.aetherium.skills;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;
import java.io.File;
import java.util.*;

/** Server-side, bounded particle spells; no block edits or asynchronous Bukkit calls. */
public final class SpellEngine implements CommandExecutor, TabCompleter, Listener {
 private final JavaPlugin plugin;
 private YamlConfiguration spells;
 private final Map<UUID,Map<String,Long>> cooldowns=new HashMap<>();
 private final Map<UUID,Double> mana=new HashMap<>();
 private final Map<UUID,Long> manaTick=new HashMap<>();
 private final Map<UUID,Long> lastCast=new HashMap<>();
 public SpellEngine(JavaPlugin plugin){this.plugin=plugin;reload();}
 public void reload(){
  File f=new File(plugin.getDataFolder(),"spells.yml");
  if(!f.exists())plugin.saveResource("spells.yml",false);
  spells=YamlConfiguration.loadConfiguration(f);
 }
 @EventHandler public void quit(PlayerQuitEvent e){UUID id=e.getPlayer().getUniqueId();cooldowns.remove(id);mana.remove(id);manaTick.remove(id);lastCast.remove(id);}
 double availableMana(Player p){
  UUID id=p.getUniqueId();long now=System.currentTimeMillis();long last=manaTick.getOrDefault(id,now);
  double next=Math.min(100,mana.getOrDefault(id,100d)+Math.max(0,now-last)/1000d*4);
  mana.put(id,next);manaTick.put(id,now);return next;
 }

 void catalog(Player p,List<String[]> rows){
  var root=spells.getConfigurationSection("spells");
  if(root==null)return;
  for(String id:root.getKeys(false)){
   var s=root.getConfigurationSection(id);
   if(s==null||!s.getBoolean("enabled",false))continue;
   String family=s.getString("school","");
   rows.add(new String[]{"spell:"+id,s.getString("name",id),String.valueOf(CharacterBridge.spellAllowed(p,family)),
    family+" · "+s.getString("effect",""),"Coste "+s.getInt("mana-cost",15)+" · "+s.getInt("cooldown-ticks",80)/20.0+" s"});
  }
 }
 @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
  if(!(sender instanceof Player p)){sender.sendMessage("Solo jugadores.");return true;}
  if(args.length==0||args[0].equalsIgnoreCase("list")){
   ConfigurationSection sec=spells.getConfigurationSection("spells");
   p.sendMessage("§dHechizos: "+(sec==null?"ninguno":String.join(", ",sec.getKeys(false)))+" §7| /spell <id> | /spell mana");return true;
  }
  if(args[0].equalsIgnoreCase("mana")){p.sendMessage("§bMana: "+(int)availableMana(p)+"/100");return true;}
  if(args.length!=1){p.sendMessage("§cUso: /spell <id>");return true;}
  String id=args[0].toLowerCase(Locale.ROOT);
  ConfigurationSection s=spells.getConfigurationSection("spells."+id);
  if(s==null||!s.getBoolean("enabled",false)){p.sendMessage("§cHechizo desconocido o desactivado.");return true;}
  if(!CharacterBridge.spellAllowed(p,s.getString("school","arcano"))){p.sendMessage("§cTu clase no puede utilizar esta escuela magica.");return true;}
  if(!CharacterBridge.validateWeapon(p))return true;
  long now=System.currentTimeMillis();
  if(now-lastCast.getOrDefault(p.getUniqueId(),0L)<250){p.sendMessage("§7Espera un momento.");return true;}
  Map<String,Long> cd=cooldowns.computeIfAbsent(p.getUniqueId(),k->new HashMap<>());
  long remain=cd.getOrDefault(id,0L)-now;
  if(remain>0){p.sendMessage("§7Enfriamiento: "+((remain+999)/1000)+"s");return true;}
  double cost=Math.max(0,Math.min(100,s.getDouble("mana-cost",15)));
  if(availableMana(p)<cost){p.sendMessage("§cMana insuficiente.");return true;}
  String effect=s.getString("effect","damage");
  double range=Math.min(24,Math.max(2,spells.getDouble("settings.max-range",14)));
  LivingEntity target=target(p,range,effect);
  if(target==null){p.sendMessage("§7No hay objetivo valido en tu mira.");return true;}
  if(effect.equals("damage")&&target instanceof Player&&(!spells.getBoolean("settings.allow-pvp",true)||!p.getWorld().getPVP())){p.sendMessage("§cPVP magico desactivado.");return true;}
  if(effect.equals("heal")||effect.equals("shield")||effect.equals("speed")){if(target!=p&&target instanceof Player&&!p.hasPermission("aetherium.spell.support")){p.sendMessage("§cNo puedes afectar a otro jugador.");return true;}}
  if(target!=null&&target!=p&&(effect.equals("damage")||java.util.Set.of("weakness","slow","knockback").contains(effect))){
   if(!CharacterBridge.combat(p,target,effect.equals("damage")?"dealSkillDamage":"permittedEffect",Math.min(9,s.getInt("power",3)*1.1+CharacterBridge.stat(p,"intellect")*.08))){
    p.sendMessage("§eEl objetivo está protegido o el ataque fue rechazado.");return true;
   }
  }
  mana.put(p.getUniqueId(),availableMana(p)-cost);
  int cdTicks=Math.max(spells.getInt("settings.minimum-cooldown-ticks",20),s.getInt("cooldown-ticks",80));
  cd.put(id,now+Math.min(36000,cdTicks)*50L);lastCast.put(p.getUniqueId(),now);
  cast(p,target,s,effect);
  p.sendMessage("§d✦ "+s.getString("name",id)+" §7(-"+(int)cost+" mana)");
  return true;
 }
 private LivingEntity target(Player p,double range,String effect){
  if(effect.equals("heal")||effect.equals("shield")||effect.equals("speed"))return p;
  org.bukkit.util.RayTraceResult hit=p.getWorld().rayTraceEntities(p.getEyeLocation(),p.getEyeLocation().getDirection(),range,0.45,e->{
   if(!(e instanceof LivingEntity)||e==p||e.isDead()||e.isInvulnerable()||
      e.hasMetadata("NPC")||e.hasMetadata("CitizensNPC")||e.hasMetadata("protected")||
      e instanceof ArmorStand||e instanceof Villager||e instanceof WanderingTrader||
      e instanceof Tameable||e instanceof AbstractHorse)return false;
   if(e instanceof Player other){
    if(other.getGameMode()==GameMode.CREATIVE||other.getGameMode()==GameMode.SPECTATOR)return false;
    if(!spells.getBoolean("settings.allow-pvp",true)||!p.getWorld().getPVP())return false;
    org.bukkit.scoreboard.Team a=p.getScoreboard().getEntryTeam(p.getName());
    org.bukkit.scoreboard.Team b=other.getScoreboard().getEntryTeam(other.getName());
    return a==null||b==null||!a.getName().equals(b.getName());
   }
   return spells.getBoolean("settings.allow-neutral-targets",true)||e instanceof Monster;
  });
  return hit!=null&&hit.getHitEntity() instanceof LivingEntity e&&p.hasLineOfSight(e)?e:null;
 }
 private void cast(Player p,LivingEntity target,ConfigurationSection s,String effect){
  World w=p.getWorld();Location loc=target.getLocation().add(0,target.getHeight()*.55,0);
  String school=s.getString("school","arcano");
  Color color=switch(school){case "fuego"->Color.fromRGB(255,105,35);case "hielo"->Color.fromRGB(95,215,255);case "divino"->Color.fromRGB(255,219,115);case "oscuro"->Color.fromRGB(117,66,164);case "naturaleza"->Color.fromRGB(96,210,112);default->Color.fromRGB(174,100,250);};
  int count=Math.max(4,Math.min(80,spells.getInt("settings.max-particles-per-cast",48)));
  Particle.DustOptions dust=new Particle.DustOptions(color,1.15f);
  String shape=s.getString("shape","circle");
  for(int i=0;i<count;i++){
   double t=2*Math.PI*i/count, r=shape.equals("spiral")?0.2+1.3*i/count:shape.equals("burst")?1.4*(i%7)/7d:1.15;
   double x=Math.cos(t)*r,z=Math.sin(t)*r,y=shape.equals("sphere")?Math.sin(t*3)*.85:shape.equals("spiral")?(i/(double)count)*2-1:Math.sin(t*2)*.18;
   w.spawnParticle(Particle.DUST,loc.clone().add(x,y,z),1,0,0,0,0,dust);
  }
  w.playSound(loc,Sound.BLOCK_AMETHYST_BLOCK_CHIME,0.65f,school.equals("oscuro")?.65f:1.3f);
  int power=Math.max(1,Math.min(10,s.getInt("power",3)));
  int ticks=Math.max(20,Math.min(300,s.getInt("duration-seconds",3)*20));
  switch(effect){
   case "damage" -> { /* Applied before charging the cast. */ }
   case "slow" -> target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,ticks,Math.min(2,power/4),false,true,true));
   case "heal" -> target.setHealth(Math.min(target.getMaxHealth(),target.getHealth()+Math.min(10,power*1.5+CharacterBridge.stat(p,"spirit")*.07)));
   case "shield" -> target.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE,ticks,Math.min(1,power/5),false,true,true));
   case "speed" -> target.addPotionEffect(new PotionEffect(PotionEffectType.SPEED,ticks,Math.min(1,power/5),false,true,true));
  }
 }
 @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] args){
  if(args.length!=1)return List.of();
  ConfigurationSection sec=spells.getConfigurationSection("spells");if(sec==null)return List.of();
  List<String> names=new ArrayList<>(List.of("list","mana"));
  for(String id:sec.getKeys(false))if(sender instanceof Player p&&CharacterBridge.spellAllowed(p,spells.getString("spells."+id+".school","arcano")))names.add(id);
  return names.stream().filter(x->x.startsWith(args[0].toLowerCase(Locale.ROOT))).limit(30).toList();
 }
}

