package dev.wikishot.client.module;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The sixteen vanilla wool/fleece colours, in vanilla wool damage order (0 white … 15 black).
 *
 * <p>
 * One table is shared by every provider which needs a colour axis, so the catalog can never grow a second,
 * contradictory ordering or translation. Two verified consumers exist today:
 * </p>
 *
 * <ul>
 * <li>{@code EntitySheep#setFleeceColor(int)} stores this index directly in the fleece nibble of DataWatcher 16.</li>
 * <li>{@code EntityWolf#setCollarColor(int)} stores {@code index & 15} in DataWatcher 20, and
 * {@code RenderWolf.shouldRenderPass} tints the collar with {@code EntitySheep.fleeceColorTable[getCollarColor()]}
 * — the very same table and order.</li>
 * </ul>
 *
 * <p>
 * Note that this is the wool damage space, <em>not</em> the dye damage space: vanilla converts a dye to a collar
 * index with {@code BlockColored.func_150032_b(dyeDamage)}, which is {@code ~dyeDamage & 15}. The wolf's default
 * collar is {@code func_150032_b(1)} = 14 = red in this table.
 * </p>
 *
 * <p>
 * Chinese names are the official vanilla 1.7.10 zh_CN strings taken from {@code item.fireworksCharge.*}.
 * </p>
 */
final class VanillaWoolColor {

    static final VanillaWoolColor[] VALUES = { color(0, "white", "White", "白色"), color(1, "orange", "Orange", "橙色"),
        color(2, "magenta", "Magenta", "品红色"), color(3, "light_blue", "Light Blue", "淡蓝色", "lightblue", "light blue"),
        color(4, "yellow", "Yellow", "黄色"), color(5, "lime", "Lime", "黄绿色", "light green"),
        color(6, "pink", "Pink", "粉红色"), color(7, "gray", "Gray", "灰色", "grey"),
        color(8, "light_gray", "Light Gray", "淡灰色", "silver", "lightgray", "light grey"),
        color(9, "cyan", "Cyan", "青色"), color(10, "purple", "Purple", "紫色"), color(11, "blue", "Blue", "蓝色"),
        color(12, "brown", "Brown", "棕色"), color(13, "green", "Green", "绿色"), color(14, "red", "Red", "红色"),
        color(15, "black", "Black", "黑色") };

    /** Vanilla wool damage value; also the fleece and wolf-collar DataWatcher value. */
    final int index;
    /** Stable, lowercase variant-id fragment. */
    final String id;
    final String englishName;
    final String chineseName;
    private final List<String> extraAliases;

    private VanillaWoolColor(int index, String id, String englishName, String chineseName, String[] extraAliases) {
        this.index = index;
        this.id = id;
        this.englishName = englishName;
        this.chineseName = chineseName;
        this.extraAliases = Collections.unmodifiableList(Arrays.asList(extraAliases));
    }

    /** Alternative spellings a user is likely to type; empty for colours with one obvious name. */
    List<String> extraAliases() {
        return extraAliases;
    }

    private static VanillaWoolColor color(int index, String id, String englishName, String chineseName,
        String... extraAliases) {
        return new VanillaWoolColor(index, id, englishName, chineseName, extraAliases);
    }
}
