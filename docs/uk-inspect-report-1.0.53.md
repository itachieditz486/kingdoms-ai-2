# Real signatures of UnstableKingdoms-1.0.53.jar (produced locally by scripts/inspect-uk.py; names/descriptors only)

All 10 bindings used by the add-on match exactly (306 classes read):
Bots.isOurs(String):boolean · Bots.follow(String,String):void · Bots.attack(String,String):void ·
VexBotBridge.walkTo(String,Vec3d,String):boolean · walking(String):boolean · stopWalking(String):void ·
VexBotBridge.bot(MinecraftServer,String):ServerPlayerEntity · Places.byName(String):Places$Place ·
Places.nearestName(double,double):String · RoyalArmy.ours(String):boolean

## dev.unstablekingdoms.game.Wars
static boolean battle(MinecraftServer, ServerWorld, String, Wars$Side, Wars$Side, BlockPos, String, int) · static boolean battle(MinecraftServer, ServerWorld, String, Faction, Faction, BlockPos) ·
void battleTick(MinecraftServer) · void botDied(String, ServerPlayerEntity) · boolean callBattle(MinecraftServer, Faction) · void clear(MinecraftServer) · boolean dryField(ServerWorld,int,int) ·
void hit(ServerPlayerEntity, String) · String holder(MinecraftServer, Bases$Plan) · Bases$Plan nearestContestedFor(ServerPlayerEntity, double) · Faction owner(MinecraftServer, Bases$Plan) ·
void siege(ServerPlayerEntity, Npcs$Npc) · boolean start(MinecraftServer, ServerWorld, Bases$Plan) · void tick(MinecraftServer) · float townFactor(ServerPlayerEntity, String) · String townName(Bases$Plan)

## dev.unstablekingdoms.game.RoyalArmy
fields: static int POINTS_PER_SEC, PER_BLOW, MAX_FIELD, MAX_KITS · static RoyalArmy$Recruiter[] RECRUITERS · static String[] CATS, ORDERS
void action(ServerPlayerEntity, String) · boolean blow(ServerPlayerEntity) · void botDied(String) · void clear(MinecraftServer) · String factionName(ServerPlayerEntity) · boolean isHorn(ItemStack) ·
void joined(ServerPlayerEntity) · void open(ServerPlayerEntity, boolean) · boolean ours(String) · int points(ServerPlayerEntity) · int reserve(ServerPlayerEntity) · ItemStack shield(MinecraftServer, String) ·
void tick(MinecraftServer) · void welcome(ServerPlayerEntity)

## dev.unstablekingdoms.game.Hiring
void assassin(ServerPlayerEntity, String, String, String) · void clear(MinecraftServer) · void hire(ServerPlayerEntity, String) · void hire(ServerPlayerEntity, String, int) ·
boolean leaderDown(MinecraftServer, String) · JsonObject page(ServerPlayerEntity) · void playerDied(ServerPlayerEntity, String) · void tick(MinecraftServer)

## dev.unstablekingdoms.game.Memory
void note(MinecraftServer, String, ServerPlayerEntity, String) · void witnessed(MinecraftServer, ServerPlayerEntity, double, String, String)

## dev.unstablekingdoms.game.Npcs
field static int CREW_MAX · void choose(ServerPlayerEntity,String,String) · void crewKill(MinecraftServer,String) · void defend(MinecraftServer,ServerPlayerEntity,ServerPlayerEntity) ·
Npcs$Npc get(MinecraftServer,String,Npcs$Kind) · int level(Npcs$Npc) · void picked(ServerPlayerEntity,String,int) · void reward(MinecraftServer,String,UUID,int) ·
String roleOf(MinecraftServer,String,Bots$Info) · Npcs$Store store(MinecraftServer) · void talk(ServerPlayerEntity,ServerPlayerEntity[,boolean]) · void tick(MinecraftServer)
Npcs$Npc fields: String name · Npcs$Kind kind · float kindness, greed, brave, honest · String home · Map friend, chatted, memory · UUID companionOf · int xp · methods friend(UUID):int, remember(UUID,String)

## Others relevant
VexBotBridge also exposes: attack, hunt(String,String):boolean · giveKit/giveOriginalKit(MinecraftServer,ServerPlayerEntity,String):boolean · kitExists, kits, loadKit · spawn/spawnWith · bots():List · isBot.
Bots.get(MinecraftServer,String):ServerPlayerEntity · Bots.MINE (static Map) · Places.ALL/EVERY (static List) · Wanderers.tick / Crowds.isCrowd / Guards.entered|answer / Jobs.* (see full report in your local run).
