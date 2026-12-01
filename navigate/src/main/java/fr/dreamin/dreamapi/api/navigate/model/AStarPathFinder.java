package fr.dreamin.dreamapi.api.navigate.model;

import com.destroystokyo.paper.MaterialSetTag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.jetbrains.annotations.NotNull;

import java.util.*;

public final class AStarPathFinder {

  public static final Set<Material> CLIMBABLE_MATERIALS;
  public static final Set<Material> PASSABLE_MATERIALS;
  private static final boolean REGISTRY_AVAILABLE;

  static {
    final var climbables = EnumSet.of(
      Material.LADDER,
      Material.VINE,
      Material.SCAFFOLDING,
      Material.TWISTING_VINES,
      Material.TWISTING_VINES_PLANT,
      Material.WEEPING_VINES,
      Material.WEEPING_VINES_PLANT,
      Material.CAVE_VINES,
      Material.CAVE_VINES_PLANT
    );

    final var passable = EnumSet.of(
      Material.AIR, Material.CAVE_AIR, Material.VOID_AIR, Material.WATER, Material.LAVA,
      Material.SHORT_GRASS, Material.TALL_GRASS, Material.FERN, Material.LARGE_FERN,
      Material.COBWEB, Material.TRIPWIRE, Material.TORCH, Material.WALL_TORCH,
      Material.REDSTONE_TORCH, Material.REDSTONE_WALL_TORCH, Material.LEVER,
      Material.SUGAR_CANE, Material.KELP, Material.SEAGRASS, Material.TALL_SEAGRASS,
      Material.REDSTONE_WIRE, Material.REPEATER, Material.COMPARATOR, Material.SNOW,
      Material.BAMBOO_SAPLING, Material.SWEET_BERRY_BUSH, Material.GLOW_LICHEN,
      Material.SCULK_VEIN, Material.SMALL_DRIPLEAF
    );
    passable.addAll(climbables);

    for (final var mat : Material.values()) {
      final var name = mat.name();
      if (name.endsWith("_CARPET") || name.endsWith("_BUTTON") || name.endsWith("_PRESSURE_PLATE")
          || name.endsWith("_RAIL") || name.endsWith("_SAPLING") || name.endsWith("_CANDLE")
          || name.endsWith("_BANNER") || name.endsWith("_SIGN") || name.endsWith("_WALL_SIGN")
          || name.endsWith("_CORAL") || name.endsWith("_CORAL_FAN") || name.endsWith("_CORAL_WALL_FAN"))
        passable.add(mat);
    }

    try {
      if (Bukkit.getServer() != null) {
        climbables.addAll(MaterialSetTag.CLIMBABLE.getValues());
        passable.addAll(climbables);
        passable.addAll(MaterialSetTag.BUTTONS.getValues());
        passable.addAll(MaterialSetTag.FLOWERS.getValues());
        passable.addAll(MaterialSetTag.FLOWER_POTS.getValues());
        passable.addAll(MaterialSetTag.PRESSURE_PLATES.getValues());
        passable.addAll(MaterialSetTag.WOOL_CARPETS.getValues());
        passable.addAll(MaterialSetTag.RAILS.getValues());
        passable.addAll(MaterialSetTag.DOORS.getValues());
      }
    } catch (Throwable ignored) {}

    CLIMBABLE_MATERIALS = Collections.unmodifiableSet(climbables);
    PASSABLE_MATERIALS = Collections.unmodifiableSet(passable);

    var registryOk = false;
    try {
      if (Bukkit.getServer() != null) {
        Material.STONE.isSolid();
        registryOk = true;
      }
    } catch (Throwable ignored) {
      registryOk = false;
    }
    REGISTRY_AVAILABLE = registryOk;
  }

  private static final int MAX_PATHFINDING_ITERATIONS = 100000;

  private static final int MAX_PRE_PATHFINDING_RADIUS = 32;

  private final boolean safeMode;

  private final Set<Material> allowedMaterials;
  private final Set<Material> ignoredMaterials;

  // ###############################################################
  // --------------------- CONSTRUCTOR METHODS ---------------------
  // ###############################################################

  public AStarPathFinder(final boolean safeMode, final @NotNull Set<Material> allowedMaterials, final @NotNull Set<Material> ignoredMaterials) {
    this.safeMode = safeMode;
    this.allowedMaterials = allowedMaterials;
    this.ignoredMaterials = ignoredMaterials;
  }

  // ###############################################################
  // ----------------------- PUBLIC METHODS ------------------------
  // ###############################################################

  public List<Location> findPath(final @NotNull Location start, final @NotNull Location end) {
    if (!start.getWorld().equals(end.getWorld()))
      return Collections.emptyList();

    final var prePath = new ArrayList<Location>();
    var actualStart = start;

    if (this.allowedMaterials != null && !this.allowedMaterials.isEmpty()) {
      final var world = start.getWorld();
      final var blockBelowStart = world.getBlockAt(start.getBlockX(), start.getBlockY() - 1, start.getBlockZ());
      if (blockBelowStart != null && !this.allowedMaterials.contains(blockBelowStart.getType())) {
        prePath.addAll(findPathToClosesAllowedBlock(start));
        if (prePath.isEmpty())
          return Collections.emptyList();
        actualStart = prePath.get(prePath.size() - 1);
      }
    }

    final var openSet = new PriorityQueue<>(Comparator.comparingDouble(Node::getFCost));
    final var allNodes = new HashMap<Location, Node>();
    final var closedSet = new HashSet<Location>();

    final var startNode = new Node(actualStart, null, 0, getDistance(actualStart, end));
    openSet.add(startNode);
    allNodes.put(actualStart, startNode);
    var iterations = 0;

    while (!openSet.isEmpty()) {
      iterations++;

      if (iterations > MAX_PATHFINDING_ITERATIONS)
        return Collections.emptyList();
      final var currentNode = openSet.poll();
      if (!closedSet.add(currentNode.getLocation()))
        continue;

      if (currentNode.getLocation().getBlockX() == end.getBlockX() &&
          currentNode.getLocation().getBlockY() == end.getBlockY() &&
          currentNode.getLocation().getBlockZ() == end.getBlockZ()) {
        final var mainPath = reconstructPath(currentNode);
        final var fullPath = new ArrayList<Location>();
        for (final var loc : prePath) fullPath.add(loc.clone());

        if (!fullPath.isEmpty() && !mainPath.isEmpty() && fullPath.get(fullPath.size() - 1).equals(mainPath.get(0)))
          fullPath.remove(fullPath.size() - 1);

        for (final var loc : mainPath) fullPath.add(loc.clone());

        for (var i = 0; i < fullPath.size(); i++) {
          final var loc = fullPath.get(i);
          if (i < fullPath.size() - 1) {
            final var nextLoc = fullPath.get(i + 1);
            loc.setYaw(getYaw(loc, nextLoc));
            loc.setPitch(0F);
          } else if (i > 0) {
            final var prevLoc = fullPath.get(i - 1);
            loc.setYaw(prevLoc.getYaw());
            loc.setPitch(0F);
          }
        }

        return fullPath;
      }

      for (final var neighborLoc : getNeighbors(currentNode.getLocation(), end)) {
        if (closedSet.contains(neighborLoc))
          continue;

        final var newGCost = currentNode.getGCost() + getDistance(currentNode.getLocation(), neighborLoc);
        var neighborNode = allNodes.get(neighborLoc);
        if (neighborNode == null || newGCost < neighborNode.getGCost()) {
          neighborNode = new Node(neighborLoc, currentNode, newGCost, getDistance(neighborLoc, end));
          allNodes.put(neighborLoc, neighborNode);
          openSet.add(neighborNode);
        }
      }
    }

    return Collections.emptyList();
  }

  public List<Location> reconstructPath(final @NotNull Node endNode) {
    final var path = new ArrayList<Location>();
    var currentNode = endNode;
    while (currentNode != null) {
      path.add(currentNode.getLocation().clone());
      currentNode = currentNode.getParent();
    }
    Collections.reverse(path);
    return path;
  }

  // ###############################################################
  // ----------------------- PRIVATE METHODS -----------------------
  // ###############################################################

  private static boolean isSolid(final Material material) {
    if (material == null || material == Material.AIR || material == Material.CAVE_AIR || material == Material.VOID_AIR)
      return false;
    if (REGISTRY_AVAILABLE) {
      try {
        if (material.isAir())
          return false;
        return material.isSolid();
      } catch (Throwable ignored) {}
    }
    return !PASSABLE_MATERIALS.contains(material);
  }

  private boolean isPassable(final Material mat) {
    return mat != null && (PASSABLE_MATERIALS.contains(mat) || (this.ignoredMaterials != null && this.ignoredMaterials.contains(mat)));
  }

  private double getDistance(final @NotNull Location loc1, final @NotNull Location loc2) {
    return loc1.distance(loc2);
  }

  private List<Location> findPathToClosesAllowedBlock(final @NotNull Location start) {
    if (this.allowedMaterials == null || this.allowedMaterials.isEmpty())
      return Collections.emptyList();

    final var queue = new LinkedList<Location>();
    final var cameFrom = new HashMap<Location, Location>();
    final var visited = new HashSet<Location>();
    final var startBlockLoc = start.getBlock().getLocation();

    queue.add(startBlockLoc);
    visited.add(startBlockLoc);
    cameFrom.put(startBlockLoc, null);
    var iterations = 0;

    while (!queue.isEmpty() && iterations < MAX_PATHFINDING_ITERATIONS) {
      final var current = queue.poll();
      iterations++;
      final var world = current.getWorld();
      final var blockBelow = world.getBlockAt(current.getBlockX(), current.getBlockY() - 1, current.getBlockZ());
      if (blockBelow != null && this.allowedMaterials.contains(blockBelow.getType())) {
        final var path = new ArrayList<Location>();
        var temp = current;
        while (temp != null) {
          path.add(temp);
          temp = cameFrom.get(temp);
        }
        Collections.reverse(path);
        return path;
      }

      for (var dx = -1; dx <= 1; dx++) {
        for (var dy = -1; dy <= 1; dy++) {
          for (var dz = -1; dz <= 1; dz++) {
            if (dx != 0 || dy != 0 || dz != 0) {
              final var neighbor = new Location(current.getWorld(), current.getX() + dx,  current.getY() + dy, current.getZ() + dz);
              if (!visited.contains(neighbor) && start.distance(neighbor) < 32 && isPathableForPrePath(neighbor, current)) {
                visited.add(neighbor);
                cameFrom.put(neighbor, current);
                queue.add(neighbor);
              }
            }
          }
        }
      }
    }
    return Collections.emptyList();
  }

  private boolean isPathableForPrePath(final @NotNull Location loc, final @NotNull Location previousLoc) {
    final var world = loc.getWorld();
    if (world == null)
      return false;
    final var x = loc.getBlockX();
    final var y = loc.getBlockY();
    final var z = loc.getBlockZ();

    final var block = world.getBlockAt(x, y, z);
    final var blockAbove = world.getBlockAt(x, y + 1, z);
    final var blockBelow = world.getBlockAt(x, y - 1, z);

    if (block == null || blockAbove == null || blockBelow == null)
      return false;

    if (!isPassable(block.getType()) || !isPassable(blockAbove.getType()))
      return false;

    if (isDiagonalMove(loc, previousLoc) && !isDiagonalPassable(previousLoc, loc))
      return false;

    final var prevY = previousLoc.getBlockY();
    if (y == prevY) {
      final var belowType = blockBelow.getType();
      return (isSolid(belowType) || belowType == Material.WATER || belowType == Material.LAVA);
    }

    if (y > prevY) {
      final var yDiff = y - prevY;
      if (yDiff != 1)
        return false;
      return isSolid(blockBelow.getType());
    }

    if (y < prevY) {
      final var yDiff = prevY - y;
      if (this.safeMode) {
        if (yDiff > 3)
          return false;
        final var landingBlock = world.getBlockAt(x, y - 1, z);
        final var landingBelow = world.getBlockAt(x, y - 2, z);
        return ((landingBlock != null && isSolid(landingBlock.getType())) ||
                (landingBelow != null && isSolid(landingBelow.getType())));
      }
      var checkY = y - 1;
      while (checkY > 0) {
        final var checkBlock = world.getBlockAt(x, checkY, z);
        if (checkBlock == null)
          return false;
        final var checkType = checkBlock.getType();
        if (isSolid(checkType))
          return true;
        if (!isPassable(checkType))
          return false;
        checkY--;
      }
      return false;
    }
    return false;
  }

  private List<Location> getNeighbors(final Location loc, final Location end) {
    final var neighbors = new ArrayList<Location>();
    final var x = loc.getBlockX();
    final var y = loc.getBlockY();
    final var z = loc.getBlockZ();
    for (var dx = -1; dx <= 1; dx++) {
      for (var dy = -1; dy <= 1; dy++) {
        for (var dz = -1; dz <= 1; dz++) {
          if (dx != 0 || dy != 0 || dz != 0) {
            final var neighborLoc = new Location(loc.getWorld(), (x + dx), (y + dy), (z + dz));
            if (isWalkable(neighborLoc, loc, end))
              neighbors.add(neighborLoc);
          }
        }
      }
    }
    return neighbors;
  }

  private boolean isWalkable(final Location loc, final Location previousLoc, final Location end) {
    if (loc == null || previousLoc == null || loc.getWorld() == null)
      return false;
    final var world = loc.getWorld();
    final var x = loc.getBlockX();
    final var y = loc.getBlockY();
    final var z = loc.getBlockZ();

    final var block = world.getBlockAt(x, y, z);
    if (block == null)
      return false;
    final var blockAbove = world.getBlockAt(x, y + 1, z);
    if (blockAbove == null)
      return false;

    if (CLIMBABLE_MATERIALS.contains(block.getType()))
      return true;

    if (isDiagonalMove(loc, previousLoc) && !isDiagonalPassable(previousLoc, loc))
      return false;

    if (!isPassable(block.getType()) || !isPassable(blockAbove.getType()))
      return false;

    final var isDest = (x == end.getBlockX() && y == end.getBlockY() && z == end.getBlockZ());

    if (y == previousLoc.getBlockY()) {
      final var blockBelow = world.getBlockAt(x, y - 1, z);
      if (blockBelow == null)
        return false;
      final var belowType = blockBelow.getType();
      if (!isSolid(belowType) && belowType != Material.WATER && belowType != Material.LAVA)
        return false;
      if (!isDest && this.allowedMaterials != null && !this.allowedMaterials.isEmpty() && !this.allowedMaterials.contains(belowType))
        return false;
      return true;
    }

    if (y > previousLoc.getBlockY()) {
      final var yDiff = y - previousLoc.getBlockY();
      if (yDiff != 1)
        return false;
      final var blockBelow = world.getBlockAt(x, y - 1, z);
      if (blockBelow == null)
        return false;
      final var belowType = blockBelow.getType();
      if (!isSolid(belowType))
        return false;
      if (!isDest && this.allowedMaterials != null && !this.allowedMaterials.isEmpty() && !this.allowedMaterials.contains(belowType))
        return false;
      return true;
    }

    if (y < previousLoc.getBlockY()) {
      final var yDiff = previousLoc.getBlockY() - y;
      if (this.safeMode && yDiff > 3)
        return false;

      var checkY = y - 1;
      while (checkY > 0) {
        final var checkBlock = world.getBlockAt(x, checkY, z);
        if (checkBlock == null)
          return false;
        final var checkType = checkBlock.getType();
        if (isSolid(checkType)) {
          if (!isDest && this.allowedMaterials != null && !this.allowedMaterials.isEmpty() && !this.allowedMaterials.contains(checkType))
            return false;
          return true;
        }
        if (!isPassable(checkType))
          return false;
        checkY--;
      }
      return false;
    }
    return false;
  }

  private boolean isDiagonalMove(final @NotNull Location from, final @NotNull Location to) {
    return (from.getBlockX() != to.getBlockX() && from.getBlockZ() != to.getBlockZ());
  }

  private boolean isDiagonalPassable(final @NotNull Location from, final @NotNull Location to) {
    final var xDir = Integer.compare(to.getBlockX(), from.getBlockX());
    final var zDir = Integer.compare(to.getBlockZ(), from.getBlockZ());
    final var world = from.getWorld();
    if (world == null)
      return false;
    final var fx = from.getBlockX();
    final var fy = from.getBlockY();
    final var fz = from.getBlockZ();

    final var block1 = world.getBlockAt(fx + xDir, fy, fz);
    final var block1Above = world.getBlockAt(fx + xDir, fy + 1, fz);
    final var block2 = world.getBlockAt(fx, fy, fz + zDir);
    final var block2Above = world.getBlockAt(fx, fy + 1, fz + zDir);

    return (block1 != null && isPassable(block1.getType()) &&
            block1Above != null && isPassable(block1Above.getType()) &&
            block2 != null && isPassable(block2.getType()) &&
            block2Above != null && isPassable(block2Above.getType()));
  }

  // ###############################################################
  // ----------------------- STATIC METHODS ------------------------
  // ###############################################################

  public static String getDirection(final @NotNull Location from, final @NotNull Location to) {
    if (!from.getWorld().equals(to.getWorld()))
      return "N/A";

    final var angle = getYaw(from, to);

    if (angle >= 337.5 || angle < 22.5)
      return "South";
    if (angle >= 22.5 && angle < 67.5)
      return "South-West";
    if (angle >= 67.5 && angle < 112.5)
      return "West";
    if (angle >= 112.5 && angle < 157.5)
      return "North-West";
    if (angle >= 157.5 && angle < 202.5)
      return "North";
    if (angle >= 202.5 && angle < 247.5)
      return "North-East";
    if (angle >= 247.5 && angle < 292.5)
      return "East";
    if (angle >= 292.5 && angle < 337.5)
      return "South-East";

    return "N/A";
  }

  public static float getYaw(final @NotNull Location from, final @NotNull Location to) {
    if (!from.getWorld().equals(to.getWorld()))
      return 0F;

    final var dx = to.getX() - from.getX();
    final var dz = to.getZ() - from.getZ();

    if (dx == 0 && dz == 0)
      return from.getYaw();

    return (float) ((Math.toDegrees(Math.atan2(-dx, dz)) + 360.0) % 360.0);
  }

  public static float getPitch(final @NotNull Location from, final @NotNull Location to) {
    if (!from.getWorld().equals(to.getWorld()))
      return 0F;

    final var dx = to.getX() - from.getX();
    final var dy = to.getY() - from.getY();
    final var dz = to.getZ() - from.getZ();

    final var distanceXZ = Math.sqrt(dx * dx + dz * dz);
    if (distanceXZ == 0)
      return dy > 0 ? -90F : (dy < 0 ? 90F : 0F);

    final var pitch = -Math.toDegrees(Math.atan2(dy, distanceXZ));

    return (float) pitch;
  }

  public static int getDistance2D(final @NotNull Location from, final @NotNull Location to) {
    if (!from.getWorld().equals(to.getWorld()))
      return -1;
    return (int) Math.sqrt(Math.pow(to.getX() - from.getX(), 2) + Math.pow(to.getZ() - from.getZ(), 2));
  }

}
