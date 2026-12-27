package com.teamsplus;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.entity.Projectile;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

public final class TeamsPlus extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private File dataFile;
    private YamlConfiguration data;
    private final Map<UUID, String> chatMode = new HashMap<>();
    private final Map<UUID, Inventory> openChests = new HashMap<>();
    private final Map<UUID, String> openChestTeam = new HashMap<>();
    private final Map<UUID, String> openMenus = new HashMap<>();
    private final Map<String, Inventory> echests = new HashMap<>();
    private final Map<String, NamedTextColor> colors = new LinkedHashMap<>();

    @Override public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "teams.yml");
        if (!dataFile.exists()) try { getDataFolder().mkdirs(); dataFile.createNewFile(); } catch (IOException e) { getLogger().severe("Could not create teams.yml: " + e.getMessage()); }
        data = YamlConfiguration.loadConfiguration(dataFile);
        initColors();
        Objects.requireNonNull(getCommand("team")).setExecutor(this);
        Objects.requireNonNull(getCommand("team")).setTabCompleter(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        loadEchests();
        Bukkit.getScheduler().runTask(this, this::refreshAllTeams);
        getLogger().info("Teams+ enabled. Combat restrictions are not included.");
    }

    @Override public void onDisable() {
        for (Map.Entry<String, Inventory> e : echests.entrySet()) saveChest(e.getKey(), e.getValue());
        saveData();
    }

    private void initColors() {
        colors.put("red", NamedTextColor.RED); colors.put("blue", NamedTextColor.BLUE);
        colors.put("aqua", NamedTextColor.AQUA); colors.put("green", NamedTextColor.GREEN);
        colors.put("yellow", NamedTextColor.YELLOW); colors.put("purple", NamedTextColor.LIGHT_PURPLE);
        colors.put("gold", NamedTextColor.GOLD); colors.put("white", NamedTextColor.WHITE);
        colors.put("pink", NamedTextColor.LIGHT_PURPLE); colors.put("gray", NamedTextColor.GRAY);
        colors.put("darkgreen", NamedTextColor.DARK_GREEN); colors.put("darkred", NamedTextColor.DARK_RED);
    }

    private void saveData() { try { data.save(dataFile); } catch (IOException e) { getLogger().severe("Could not save teams.yml: " + e.getMessage()); } }
    private String path(String team, String key) { return "teams." + team.toLowerCase(Locale.ROOT) + "." + key; }
    private Set<String> teamNames() { ConfigurationSection s = data.getConfigurationSection("teams"); return s == null ? new HashSet<>() : s.getKeys(false); }
    private String teamOf(UUID id) { for (String t : teamNames()) if (data.getStringList(path(t,"members")).contains(id.toString())) return t; return null; }
    private String owner(String team) { return data.getString(path(team,"owner")); }
    private boolean isOwner(Player p, String t) { return owner(t) != null && owner(t).equals(p.getUniqueId().toString()); }
    private boolean isCoOwner(Player p, String t) { return data.getStringList(path(t,"coowners")).contains(p.getUniqueId().toString()); }
    private boolean canManageWarps(Player p, String t) { return isOwner(p,t) || isCoOwner(p,t); }
    private String display(String team) { return ChatColor.translateAlternateColorCodes('&', data.getString(path(team,"display"), team)); }
    private void msg(CommandSender s, String text) { s.sendMessage(ChatColor.translateAlternateColorCodes('&', "&8[&bTeams+&8] &7" + text)); }
    private void requirePlayer(CommandSender s) { if (!(s instanceof Player)) msg(s,"This command can only be used by a player."); }
    private int maxMembers() { return getConfig().getInt("teams.max-members",5); }
    private int maxWarps() { return getConfig().getInt("teams.max-warps",4); }
    private boolean hasTeam(Player p) { return teamOf(p.getUniqueId()) != null; }
    private List<String> members(String t) { return data.getStringList(path(t,"members")); }
    private String pretty(UUID id) { OfflinePlayer p = Bukkit.getOfflinePlayer(id); return p.getName() == null ? id.toString().substring(0,8) : p.getName(); }
    private void createTeam(Player p, String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (!key.matches("[a-z0-9_-]{3,16}")) { msg(p,"Team names must be 3-16 characters (letters, numbers, _ or -)."); return; }
        if (teamNames().contains(key)) { msg(p,"That team already exists."); return; }
        if (hasTeam(p)) { msg(p,"Leave your current team first."); return; }
        data.set(path(key,"display"), name); data.set(path(key,"owner"),p.getUniqueId().toString()); data.set(path(key,"members"),List.of(p.getUniqueId().toString()));
        data.set(path(key,"coowners"),new ArrayList<>()); data.set(path(key,"invites"),new ArrayList<>()); data.set(path(key,"warps"),new HashMap<>()); data.set(path(key,"pvp"),false); data.set(path(key,"allies"),new ArrayList<>()); data.set(path(key,"color"),"aqua");
        saveData(); refreshTeam(key); msg(p,"Created team &b"+name+"&7.");
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        if (a.length == 0) { help(sender); return true; }
        String sub=a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("list")) { msg(sender,"Teams: &f"+(teamNames().isEmpty()?"none":String.join(", ",teamNames()))); return true; }
        if (sub.equals("create")) { if (!(sender instanceof Player p)) { requirePlayer(sender); return true; } if(a.length<2){msg(sender,"Usage: /team create <name>");return true;} createTeam(p,a[1]); return true; }
        if (!(sender instanceof Player p)) { requirePlayer(sender); return true; }
        String t=teamOf(p.getUniqueId());
        switch(sub) {
            case "invite" -> { if(a.length<2||t==null){msg(p,"Usage: /team invite <player>");break;} if(!isOwner(p,t)&&!isCoOwner(p,t)){msg(p,"Only the owner or co-owner can invite players.");break;} Player target=Bukkit.getPlayerExact(a[1]); if(target==null){msg(p,"That player is not online.");break;} if(teamOf(target.getUniqueId())!=null){msg(p,"That player is already in a team.");break;} List<String> inv=data.getStringList(path(t,"invites")); inv.add(target.getUniqueId().toString()); data.set(path(t,"invites"),inv); saveData(); msg(p,"Invitation sent to "+target.getName()+"."); msg(target,"You were invited to team &b"+display(t)+"&7. Use &f/team accept "+t+"&7."); }
            case "accept" -> { if(a.length<2){msg(p,"Usage: /team accept <team>");break;} if(hasTeam(p)){msg(p,"Leave your current team first.");break;} String key=a[1].toLowerCase(Locale.ROOT); if(!teamNames().contains(key)||!data.getStringList(path(key,"invites")).contains(p.getUniqueId().toString())){msg(p,"You do not have an invite to that team.");break;} List<String> mem=members(key); if(mem.size()>=maxMembers()){msg(p,"That team is full.");break;} mem.add(p.getUniqueId().toString()); data.set(path(key,"members"),mem); List<String> inv=data.getStringList(path(key,"invites"));inv.remove(p.getUniqueId().toString());data.set(path(key,"invites"),inv);saveData();refreshTeam(key);msg(p,"You joined "+display(key)+"&7."); }
            case "leave" -> { if(t==null){msg(p,"You are not in a team.");break;} if(isOwner(p,t)){msg(p,"Transfer ownership or disband the team first.");break;} removeMember(t,p.getUniqueId());msg(p,"You left the team."); }
            case "kick" -> { if(t==null||!isOwner(p,t)){msg(p,"Only the team owner can kick members.");break;} if(a.length<2){msg(p,"Usage: /team kick <player>");break;} UUID id=findMember(t,a[1]); if(id==null){msg(p,"That player is not in your team.");break;} if(id.toString().equals(owner(t))){msg(p,"You cannot kick the owner.");break;} removeMember(t,id);msg(p,"Member removed."); }
            case "promote","demote" -> { if(t==null||!isOwner(p,t)||a.length<2){msg(p,"Usage: /team "+sub+" <player> (owner only)");break;} UUID id=findMember(t,a[1]); if(id==null||id.equals(p.getUniqueId())){msg(p,"Choose another team member.");break;} List<String> co=data.getStringList(path(t,"coowners")); if(sub.equals("promote")){if(!co.contains(id.toString()))co.add(id.toString());msg(p,pretty(id)+" is now a co-owner.");}else{co.remove(id.toString());msg(p,pretty(id)+" is no longer a co-owner.");}data.set(path(t,"coowners"),co);saveData(); }
            case "transfer" -> { if(t==null||!isOwner(p,t)||a.length<2){msg(p,"Usage: /team transfer <player> (owner only)");break;} UUID id=findMember(t,a[1]);if(id==null||id.equals(p.getUniqueId())){msg(p,"Choose another team member.");break;}data.set(path(t,"owner"),id.toString());List<String> co=data.getStringList(path(t,"coowners"));co.remove(id.toString());data.set(path(t,"coowners"),co);saveData();msg(p,"Ownership transferred to "+pretty(id)+"."); }
            case "disband" -> { if(t==null||!isOwner(p,t)){msg(p,"Only the owner can disband the team.");break;} for(String member:members(t)){Player online=Bukkit.getPlayer(UUID.fromString(member));if(online!=null)msg(online,"Your team has been disbanded.");} data.set("teams."+t,null);echests.remove(t);saveData();refreshAllTeams(); }
            case "info" -> { if(t==null){msg(p,"You are not in a team.");break;} msg(p,"Team: &b"+display(t)+" &7| Owner: &f"+pretty(UUID.fromString(owner(t)))+" &7| Members: &f"+members(t).size()+"/"+maxMembers()+" &7| Warps: &f"+data.getConfigurationSection(path(t,"warps")).getKeys(false).size()+"/"+maxWarps()); }
            case "members" -> { if(t==null){msg(p,"You are not in a team.");break;} msg(p,"Members: &f"+members(t).stream().map(s->pretty(UUID.fromString(s))).collect(Collectors.joining(", "))); }
            case "sethome" -> { if(t==null||!canManageWarps(p,t)){msg(p,"Only the owner or co-owner can set the team home.");break;} data.set(path(t,"home"),serialize(p.getLocation()));saveData();msg(p,"Team home set."); }
            case "home" -> { if(t==null){msg(p,"You are not in a team.");break;} Location l=deserialize(data.getString(path(t,"home")));if(l==null){msg(p,"Your team has no home set.");break;}p.teleport(l);msg(p,"Teleported to team home."); }
            case "setwarp" -> { if(t==null||!canManageWarps(p,t)||a.length<2){msg(p,"Usage: /team setwarp <name> (owner/co-owner)");break;} String n=a[1].toLowerCase(Locale.ROOT);ConfigurationSection ws=data.getConfigurationSection(path(t,"warps"));int count=ws==null?0:ws.getKeys(false).size();if((ws==null||!ws.contains(n))&&count>=maxWarps()){msg(p,"Your team has reached its "+maxWarps()+" warp limit.");break;}data.set(path(t,"warps")+"."+n,serialize(p.getLocation()));saveData();msg(p,"Team warp '&b"+n+"&7' saved."); }
            case "warp" -> { if(t==null||a.length<2){msg(p,"Usage: /team warp <name>");break;} Location l=deserialize(data.getString(path(t,"warps")+"."+a[1].toLowerCase(Locale.ROOT)));if(l==null){msg(p,"That team warp does not exist.");break;}p.teleport(l);msg(p,"Teleported to team warp."); }
            case "warps" -> { if(t==null){msg(p,"You are not in a team.");break;}ConfigurationSection ws=data.getConfigurationSection(path(t,"warps"));msg(p,"Warps: &f"+(ws==null||ws.getKeys(false).isEmpty()?"none":String.join(", ",ws.getKeys(false)))); }
            case "rename" -> { if(t==null||!isOwner(p,t)||a.length<2){msg(p,"Usage: /team rename <name> (owner only)");break;}String nn=a[1].toLowerCase(Locale.ROOT);if(!nn.matches("[a-z0-9_-]{3,16}")||teamNames().contains(nn)){msg(p,"Invalid or already-used team name.");break;}ConfigurationSection old=data.getConfigurationSection("teams."+t);Map<String,Object> values=old.getValues(true);data.set("teams."+t,null);data.createSection("teams."+nn,values);saveData();refreshAllTeams();msg(p,"Team renamed to "+nn+"."); }
            case "pvp" -> { if(t==null||!isOwner(p,t)){msg(p,"Only the owner can toggle team PvP.");break;}boolean v=!data.getBoolean(path(t,"pvp"));data.set(path(t,"pvp"),v);saveData();msg(p,"Friendly fire is now "+(v?"enabled":"disabled")+"."); }
            case "chat" -> { if(t==null){msg(p,"You are not in a team.");break;}if(chatMode.containsKey(p.getUniqueId())){chatMode.remove(p.getUniqueId());msg(p,"Team chat disabled.");}else{chatMode.put(p.getUniqueId(),t);msg(p,"Team chat enabled.");} }
            case "color","colour" -> { if(t==null||!isOwner(p,t)||a.length<2){msg(p,"Usage: /team color <colour> (owner only)");break;}String c=a[1].toLowerCase(Locale.ROOT);if(!colors.containsKey(c)){msg(p,"Colours: "+String.join(", ",colors.keySet()));break;}data.set(path(t,"color"),c);saveData();refreshTeam(t);msg(p,"Team colour set to "+c+"."); }
            case "ally" -> { if(t==null||!isOwner(p,t)||a.length<2){msg(p,"Usage: /team ally <team> (owner only)");break;}String other=a[1].toLowerCase(Locale.ROOT);if(!teamNames().contains(other)||other.equals(t)){msg(p,"That team cannot be allied.");break;}List<String> al=data.getStringList(path(t,"allies"));if(!al.contains(other))al.add(other);data.set(path(t,"allies"),al);saveData();msg(p,"Alliance request recorded with "+other+"."); }
            case "unally" -> { if(t==null||!isOwner(p,t)||a.length<2){msg(p,"Usage: /team unally <team> (owner only)");break;}List<String> al=data.getStringList(path(t,"allies"));al.remove(a[1].toLowerCase(Locale.ROOT));data.set(path(t,"allies"),al);saveData();msg(p,"Alliance removed."); }
            case "echest" -> { if(t==null){msg(p,"You are not in a team.");break;}Inventory inv=echests.computeIfAbsent(t,k->Bukkit.createInventory(null,27,ChatColor.DARK_AQUA+"Team Echest: "+display(k)));p.openInventory(inv);openChests.put(p.getUniqueId(),inv);openChestTeam.put(p.getUniqueId(),t); }
            case "settings" -> { if(t==null){msg(p,"You are not in a team.");break;}openSettings(p,t); }
            default -> help(p);
        }
        return true;
    }

    private UUID findMember(String t,String name){for(String s:members(t)){UUID id=UUID.fromString(s);if(pretty(id).equalsIgnoreCase(name))return id;}return null;}
    private void removeMember(String t,UUID id){List<String> m=members(t);m.remove(id.toString());data.set(path(t,"members"),m);List<String> co=data.getStringList(path(t,"coowners"));co.remove(id.toString());data.set(path(t,"coowners"),co);saveData();Player p=Bukkit.getPlayer(id);if(p!=null)chatMode.remove(id);refreshTeam(t);}
    private String serialize(Location l){return l.getWorld().getName()+","+l.getX()+","+l.getY()+","+l.getZ()+","+l.getYaw()+","+l.getPitch();}
    private Location deserialize(String s){if(s==null)return null;try{String[] p=s.split(",");World w=Bukkit.getWorld(p[0]);return w==null?null:new Location(w,Double.parseDouble(p[1]),Double.parseDouble(p[2]),Double.parseDouble(p[3]),Float.parseFloat(p[4]),Float.parseFloat(p[5]));}catch(Exception e){return null;}}
    private void loadEchests(){for(String t:teamNames()){File f=new File(getDataFolder(),"echest-"+t+".yml");if(!f.exists())continue;YamlConfiguration y=YamlConfiguration.loadConfiguration(f);Inventory inv=Bukkit.createInventory(null,27,ChatColor.DARK_AQUA+"Team Echest: "+display(t));List<?> items=y.getList("items",List.of());for(int i=0;i<Math.min(27,items.size());i++)if(items.get(i) instanceof ItemStack item)inv.setItem(i,item);echests.put(t,inv);}}
    private void saveChest(String t,Inventory inv){YamlConfiguration y=new YamlConfiguration();y.set("items",Arrays.asList(inv.getContents()));try{y.save(new File(getDataFolder(),"echest-"+t+".yml"));}catch(IOException e){getLogger().warning("Could not save echest for "+t);}}
    @EventHandler public void onChestClose(InventoryCloseEvent e){Player p=(Player)e.getPlayer();String t=openChestTeam.remove(p.getUniqueId());Inventory inv=openChests.remove(p.getUniqueId());if(t!=null&&inv!=null)saveChest(t,inv);}
    @EventHandler public void onChat(AsyncPlayerChatEvent e){Player p=e.getPlayer();String t=chatMode.get(p.getUniqueId());if(t==null)return;if(!Objects.equals(t,teamOf(p.getUniqueId()))){chatMode.remove(p.getUniqueId());return;}e.setCancelled(true);String message=e.getMessage();Bukkit.getScheduler().runTask(this,()->{for(String id:members(t)){Player member=Bukkit.getPlayer(UUID.fromString(id));if(member!=null)member.sendMessage(ChatColor.AQUA+"[Team] "+ChatColor.WHITE+p.getName()+": "+message);}});}
    @EventHandler public void onFriendlyFire(EntityDamageByEntityEvent e){
        if(!(e.getEntity() instanceof Player victim))return;
        Player attacker=null;
        if(e.getDamager() instanceof Player p)attacker=p;
        else if(e.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player p)attacker=p;
        if(attacker==null)return;
        String at=teamOf(attacker.getUniqueId()), vt=teamOf(victim.getUniqueId());
        if(at!=null&&at.equals(vt)&&!data.getBoolean(path(at,"pvp"),false))e.setCancelled(true);
    }

    @EventHandler public void onJoin(PlayerJoinEvent e){Bukkit.getScheduler().runTask(this,()->{String t=teamOf(e.getPlayer().getUniqueId());if(t!=null)refreshTeam(t);});}
    private void refreshAllTeams(){for(String t:teamNames())refreshTeam(t);}
    private void refreshTeam(String t){if(!getConfig().getBoolean("teams.team-color.enabled",true))return;NamedTextColor c=colors.getOrDefault(data.getString(path(t,"color"),"aqua"),NamedTextColor.AQUA);for(String id:members(t)){Player p=Bukkit.getPlayer(UUID.fromString(id));if(p==null)continue;String teamKey="tp_"+t;if(teamKey.length()>16)teamKey=teamKey.substring(0,16);Scoreboard board=p.getScoreboard();if(board==Bukkit.getScoreboardManager().getMainScoreboard())board=Bukkit.getScoreboardManager().getNewScoreboard();Team st=board.getTeam(teamKey);if(st==null)st=board.registerNewTeam(teamKey);st.setColor(ChatColor.valueOf(c.toString().toUpperCase(Locale.ROOT)));st.setPrefix(ChatColor.valueOf(c.toString().toUpperCase(Locale.ROOT))+"["+display(t)+"] ");if(!st.hasEntry(p.getName()))st.addEntry(p.getName());p.setScoreboard(board);}}
    private void openSettings(Player p,String t){Inventory inv=Bukkit.createInventory(null,27,ChatColor.DARK_AQUA+"Team Settings");inv.setItem(10,item(Material.NAME_TAG,"&bTeam Info","&7View your team details"));inv.setItem(12,item(Material.LEATHER_CHESTPLATE,"&bTeam Colour","&7Current: &f"+data.getString(path(t,"color"),"aqua"),"&7Use /team color <colour>"));inv.setItem(14,item(Material.ENDER_CHEST,"&bShared Echest","&7Open /team echest"));inv.setItem(16,item(Material.BEACON,"&bTeam Warps","&7Use /team warps"));p.openInventory(inv);openMenus.put(p.getUniqueId(),t);}
    private ItemStack item(Material m,String name,String... lore){ItemStack i=new ItemStack(m);ItemMeta meta=i.getItemMeta();meta.setDisplayName(ChatColor.translateAlternateColorCodes('&',name));meta.setLore(Arrays.stream(lore).map(s->ChatColor.translateAlternateColorCodes('&',s)).toList());i.setItemMeta(meta);return i;}
    @EventHandler public void onMenuClick(InventoryClickEvent e){if(!(e.getWhoClicked() instanceof Player p))return;String t=openMenus.get(p.getUniqueId());if(t==null||!e.getView().getTitle().equals(ChatColor.DARK_AQUA+"Team Settings"))return;e.setCancelled(true);if(e.getRawSlot()==10){msg(p,"Team: "+display(t)+" | Members: "+members(t).size()+" | Owner: "+pretty(UUID.fromString(owner(t))));}else if(e.getRawSlot()==14){p.closeInventory();p.performCommand("team echest");}else if(e.getRawSlot()==16){msg(p,"Warps: "+String.join(", ",Optional.ofNullable(data.getConfigurationSection(path(t,"warps"))).map(s->s.getKeys(false)).orElse(Set.of())));} }
    @EventHandler public void onMenuClose(InventoryCloseEvent e){if(e.getView().getTitle().equals(ChatColor.DARK_AQUA+"Team Settings"))openMenus.remove(e.getPlayer().getUniqueId());}
    private void help(CommandSender s){msg(s,"Commands: /team create, invite, accept, leave, kick, disband, info, members, promote, demote, transfer, rename, sethome, home, setwarp, warps, warp, echest, chat, pvp, color, settings, ally, unally, list");}

    @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] a){if(a.length==1)return partial(a[0],List.of("create","invite","accept","leave","kick","disband","info","members","promote","demote","transfer","rename","sethome","home","setwarp","warps","warp","echest","chat","pvp","color","settings","ally","unally","list"));if(a.length==2){String sub=a[0].toLowerCase(Locale.ROOT);String t=sender instanceof Player p?teamOf(p.getUniqueId()):null;if(sub.equals("warp")&&t!=null){ConfigurationSection ws=data.getConfigurationSection(path(t,"warps"));return partial(a[1],ws==null?List.of():new ArrayList<>(ws.getKeys(false)));}if(sub.equals("accept"))return partial(a[1],new ArrayList<>(teamNames()));if(Set.of("kick","promote","demote","transfer").contains(sub)&&t!=null)return partial(a[1],members(t).stream().map(s->pretty(UUID.fromString(s))).toList());if(sub.equals("color")||sub.equals("colour"))return partial(a[1],new ArrayList<>(colors.keySet()));if(sub.equals("ally")||sub.equals("unally"))return partial(a[1],new ArrayList<>(teamNames()));if(sub.equals("invite"))return partial(a[1],Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());}return List.of();}
    private List<String> partial(String prefix,List<String> values){return values.stream().filter(s->s.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))).sorted().toList();}
}
