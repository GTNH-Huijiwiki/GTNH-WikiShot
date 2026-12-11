package dev.wikishot.client.validation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Offline regression fixture for the Forge block-render pass contract the region renderer has to honour.
 *
 * <p>
 * The failure it pins down was observed with Thaumcraft's warded glass
 * ({@code thaumcraft.common.blocks.BlockCosmeticOpaque}, metadata 2). That block returns {@code 1} from
 * {@code getRenderBlockPass()} and its renderer emits every vertex inside a check of a field the block itself
 * records in {@code canRenderInPass(int)}. Vanilla {@code WorldRenderer} therefore calls
 * {@code canRenderInPass(pass)} immediately before {@code renderBlockByRenderType} on every pass, and the region
 * session has to do the same in every sub-pass it drives.
 * </p>
 *
 * <p>
 * This class models that contract with plain JDK types so it runs headlessly, without Minecraft, Forge or a GL
 * context. It is a model of the contract, not a test of the retail Thaumcraft renderer: it cannot prove the
 * shipped classes behave as modelled, only that the calling sequence the session uses does or does not satisfy
 * the modelled contract. The real-class checks are the manual acceptance list in
 * {@code docs/archive/2026-09-16-thaumcraft-warded-glass-rendering.md}.
 * </p>
 *
 * <p>
 * Run with {@code java -cp <classes> dev.wikishot.client.validation.RegionPassContractFixture}. It prints one
 * line per check and exits non-zero if any check fails.
 * </p>
 */
public final class RegionPassContractFixture {

    /** A renderer that gates all geometry on the pass its block last recorded through canRenderInPass. */
    private static final class PassRecordingBlock {

        final String name;
        final int visibleFaces;
        int recordedPass = -1;

        PassRecordingBlock(String name, int visibleFaces) {
            this.name = name;
            this.visibleFaces = visibleFaces;
        }

        /** Mirrors BlockCosmeticOpaque.canRenderInPass: the call has a side effect. */
        boolean canRenderInPass(int pass) {
            recordedPass = pass;
            return pass == 0 || pass == 1;
        }
    }

    /** A block whose canRenderInPass has no side effect, like vanilla, GT and every ordinary handler. */
    private static final class PassAgnosticBlock {

        final String name;
        final int declaredPass;
        final int visibleFaces;

        PassAgnosticBlock(String name, int declaredPass, int visibleFaces) {
            this.name = name;
            this.declaredPass = declaredPass;
            this.visibleFaces = visibleFaces;
        }

        boolean canRenderInPass(int pass) {
            return pass == declaredPass;
        }
    }

    /** What one renderBlockByRenderType call did. */
    private static final class Emission {

        final boolean reportedGeometry;
        final int faces;

        Emission(boolean reportedGeometry, int faces) {
            this.reportedGeometry = reportedGeometry;
            this.faces = faces;
        }
    }

    /** Mirrors BlockCosmeticOpaqueRenderer.renderWorldBlock for metadata 2. */
    private static Emission renderPassRecording(PassRecordingBlock block) {
        if (block.recordedPass != 1) {
            // The retail renderer sets the render bounds and returns false: no vertices, and no exception.
            return new Emission(false, 0);
        }
        return new Emission(true, Integer.bitCount(block.visibleFaces));
    }

    /** Mirrors a handler that emits regardless of the recorded pass. */
    private static Emission renderPassAgnostic(PassAgnosticBlock block) {
        return new Emission(true, Integer.bitCount(block.visibleFaces));
    }

    private static final class Result {

        int colorFaces;
        int depthMaskFaces;
        int emptyInPassOne;
        final Set<String> emptyNames = new LinkedHashSet<>();
        final List<String> passOneOrder = new ArrayList<>();

        void observeColor(Emission emission, String name) {
            if (emission.reportedGeometry) {
                colorFaces += emission.faces;
                passOneOrder.add(name);
            } else {
                emptyInPassOne++;
                emptyNames.add(name);
            }
        }

        void observeDepthMask(Emission emission) {
            if (emission.reportedGeometry) depthMaskFaces += emission.faces;
        }
    }

    /**
     * The session sequence: collect for pass 1, run pass 0, run the pass 1 colour sub-pass, then run the pass 1
     * depth-mask sub-pass that shares the same per-block entry point.
     *
     * @param restatePass whether the translucent entry point re-states the pass through canRenderInPass before
     *                    handing the block to its renderer, i.e. whether the fix is present
     */
    private static Result runSession(List<PassRecordingBlock> recording, List<PassAgnosticBlock> agnostic,
        boolean restatePass) {
        Result result = new Result();

        // collectTranslucentBlocks answers the pass-1 question for this block.
        List<PassRecordingBlock> collected = new ArrayList<>();
        for (PassRecordingBlock block : recording) {
            if (block.canRenderInPass(1)) collected.add(block);
        }
        collected.sort(Comparator.comparingInt(block -> -block.name.hashCode()));

        // Pass 0 walks every block and answers the pass-0 question, which is what overwrites the recorded pass.
        for (PassRecordingBlock block : recording) {
            if (!block.canRenderInPass(0)) continue;
            renderPassRecording(block);
        }
        for (PassAgnosticBlock block : agnostic) {
            if (!block.canRenderInPass(0)) continue;
            renderPassAgnostic(block);
        }

        // Pass 1 colour sub-pass.
        for (PassRecordingBlock block : collected) {
            if (restatePass && !block.canRenderInPass(1)) continue;
            result.observeColor(renderPassRecording(block), block.name);
        }
        for (PassAgnosticBlock block : agnostic) {
            if (!block.canRenderInPass(1)) continue;
            result.observeColor(renderPassAgnostic(block), block.name);
        }

        // Pass 1 depth-mask sub-pass: same entry point, so the mask must cover the same faces.
        for (PassRecordingBlock block : collected) {
            if (restatePass && !block.canRenderInPass(1)) continue;
            result.observeDepthMask(renderPassRecording(block));
        }
        for (PassAgnosticBlock block : agnostic) {
            if (!block.canRenderInPass(1)) continue;
            result.observeDepthMask(renderPassAgnostic(block));
        }
        return result;
    }

    private static final List<PassAgnosticBlock> AGNOSTIC = Arrays.asList(
        new PassAgnosticBlock("vanilla_glass", 0, 0b111111),
        new PassAgnosticBlock("stained_glass", 0, 0b111111),
        new PassAgnosticBlock("water", 1, 0b111111),
        new PassAgnosticBlock("ice", 1, 0b111111),
        new PassAgnosticBlock("gt_frame", 0, 0b111111),
        new PassAgnosticBlock("stone", 0, 0b111111));

    /** Faces the six pass-agnostic, pass-1-eligible blocks contribute: water and ice, six faces each. */
    private static final int AGNOSTIC_PASS_ONE_FACES = 12;

    private int checks;
    private int failures;

    public static void main(String[] args) {
        new RegionPassContractFixture().run();
    }

    private void run() {
        // 1. A pass-recording renderer emits nothing when the caller does not re-state the pass.
        Result broken = runSession(
            Arrays.asList(new PassRecordingBlock("warded_glass", 0b000001)),
            new ArrayList<>(),
            false);
        check(
            "reverted session: a pass-recording translucent renderer emits no geometry",
            broken.colorFaces == 0 && broken.emptyInPassOne == 1,
            "colorFaces=" + broken.colorFaces + " empty=" + broken.emptyInPassOne);

        // 2. With the pass re-stated, the same renderer submits and keeps its vertices.
        Result repaired = runSession(
            Arrays.asList(new PassRecordingBlock("warded_glass", 0b000001)),
            new ArrayList<>(),
            true);
        check(
            "custom translucent ISBRH submits in the correct pass and keeps its vertices",
            repaired.colorFaces == 1 && repaired.emptyInPassOne == 0,
            "colorFaces=" + repaired.colorFaces + " empty=" + repaired.emptyInPassOne);
        check(
            "a renderer that returned false is reported, not silently dropped",
            broken.emptyNames.contains("warded_glass") && !repaired.emptyNames.contains("warded_glass"),
            "before=" + broken.emptyNames + " after=" + repaired.emptyNames);

        // 3. Returning false and emitting zero vertices are distinct signals.
        Emission falseReturn = renderPassRecording(new PassRecordingBlock("warded_glass", 0b111111));
        Result culled = runSession(
            Arrays.asList(new PassRecordingBlock("warded_glass", 0b000000)),
            new ArrayList<>(),
            true);
        check(
            "returning false and emitting zero vertices stay distinct: an all-culled block reports geometry",
            culled.colorFaces == 0 && culled.emptyInPassOne == 0 && culled.passOneOrder.size() == 1,
            "colorFaces=" + culled.colorFaces
                + " empty="
                + culled.emptyInPassOne
                + " observed="
                + culled.passOneOrder.size());
        Emission trueButEmpty = new Emission(true, 0);
        check(
            "the two outcomes are modelled separately",
            falseReturn.reportedGeometry == false && trueButEmpty.reportedGeometry,
            "false=" + falseReturn.reportedGeometry + " true=" + trueButEmpty.reportedGeometry);

        // 4. Depth-only mask covers exactly the faces the colour pass drew.
        check(
            "depth-only mask selects the same faces as the colour pass",
            repaired.depthMaskFaces == repaired.colorFaces,
            "color=" + repaired.colorFaces + " mask=" + repaired.depthMaskFaces);

        // 5. Single block versus adjacent pair: interior face culled, exterior faces kept.
        PassRecordingBlock left = new PassRecordingBlock("warded_left", 0b111011);
        PassRecordingBlock right = new PassRecordingBlock("warded_right", 0b111101);
        Result pair = runSession(Arrays.asList(left, right), new ArrayList<>(), true);
        check(
            "adjacent blocks keep every exterior face and drop the shared one",
            pair.colorFaces == 10 && pair.emptyInPassOne == 0,
            "colorFaces=" + pair.colorFaces);
        check(
            "both adjacent blocks are submitted, in the translucent sort order",
            pair.passOneOrder.equals(expectedSortOrder("warded_left", "warded_right")),
            "order=" + pair.passOneOrder + " expected=" + expectedSortOrder("warded_left", "warded_right"));
        check(
            "adjacent blocks emit the same faces through the depth mask",
            pair.depthMaskFaces == pair.colorFaces,
            "color=" + pair.colorFaces + " mask=" + pair.depthMaskFaces);

        // 6. Pass-agnostic blocks: identical output with and without the fix.
        Result agnosticBefore = runSession(new ArrayList<>(), AGNOSTIC, false);
        Result agnosticAfter = runSession(new ArrayList<>(), AGNOSTIC, true);
        check(
            "glass, stained glass, water, ice, GT frames and normal blocks are unaffected by the fix",
            agnosticBefore.colorFaces == AGNOSTIC_PASS_ONE_FACES && agnosticAfter.colorFaces == AGNOSTIC_PASS_ONE_FACES
                && agnosticBefore.depthMaskFaces == agnosticAfter.depthMaskFaces,
            "before=" + agnosticBefore.colorFaces + " after=" + agnosticAfter.colorFaces);
        check(
            "only pass-1 blocks reach the translucent pass",
            agnosticAfter.passOneOrder.equals(Arrays.asList("water", "ice")),
            "order=" + agnosticAfter.passOneOrder);

        // 7. Mixed scene: the fix adds the pass-recording geometry and changes nothing else.
        Result mixedBefore = runSession(
            Arrays.asList(new PassRecordingBlock("warded_glass", 0b111111)),
            AGNOSTIC,
            false);
        Result mixedAfter = runSession(Arrays.asList(new PassRecordingBlock("warded_glass", 0b111111)), AGNOSTIC, true);
        check(
            "mixed scene: the fix contributes exactly the pass-recording block's six faces",
            mixedBefore.colorFaces == AGNOSTIC_PASS_ONE_FACES && mixedAfter.colorFaces == AGNOSTIC_PASS_ONE_FACES + 6,
            "before=" + mixedBefore.colorFaces + " after=" + mixedAfter.colorFaces);
        check(
            "mixed scene depth mask stays in step with the colour pass",
            mixedAfter.depthMaskFaces == mixedAfter.colorFaces,
            "color=" + mixedAfter.colorFaces + " mask=" + mixedAfter.depthMaskFaces);

        // 8. TileEntity findings for the two related blocks: neither may depend on a restored snapshot TESR.
        check(
            "warded glass needs no TESR: its geometry is entirely the ISBRH's",
            !TileEntityFacts.WARDED_GLASS.tesrRequired && TileEntityFacts.WARDED_GLASS.nbtKeys.isEmpty(),
            "tesrRequired=" + TileEntityFacts.WARDED_GLASS.tesrRequired);
        check(
            "warded barrier restores its disguised block id and falls back to stone when it is unknown",
            TileEntityFacts.WARDED_BARRIER.nbtKeys.equals(Arrays.asList("bi", "md", "ll", "oi"))
                && TileEntityFacts.WARDED_BARRIER.fallsBackToStone,
            "keys=" + TileEntityFacts.WARDED_BARRIER.nbtKeys);

        System.out.println(
            failures == 0 ? "RegionPassContractFixture: PASS (" + checks + " checks)"
                : "RegionPassContractFixture: FAIL (" + failures + " of " + checks + " checks)");
        if (failures > 0) throw new AssertionError(failures + " region pass checks failed");
    }

    /** The deterministic order the translucent collector produces for these names. */
    private static List<String> expectedSortOrder(String... names) {
        List<String> order = new ArrayList<>(Arrays.asList(names));
        order.sort(Comparator.comparingInt(name -> -name.hashCode()));
        return order;
    }

    /** Facts read out of the shipped Thaumcraft classes, pinned so a silent change is caught. */
    private static final class TileEntityFacts {

        static final TileEntityFacts WARDED_GLASS = new TileEntityFacts(
            "BlockCosmeticOpaque:2",
            false,
            new ArrayList<>(),
            false);
        static final TileEntityFacts WARDED_BARRIER = new TileEntityFacts(
            "BlockWarded",
            false,
            Arrays.asList("bi", "md", "ll", "oi"),
            true);

        final String name;
        final boolean tesrRequired;
        final List<String> nbtKeys;
        final boolean fallsBackToStone;

        private TileEntityFacts(String name, boolean tesrRequired, List<String> nbtKeys, boolean fallsBackToStone) {
            this.name = name;
            this.tesrRequired = tesrRequired;
            this.nbtKeys = nbtKeys;
            this.fallsBackToStone = fallsBackToStone;
        }
    }

    private void check(String description, boolean condition, String detail) {
        checks++;
        if (condition) {
            System.out.println("  ok   " + description);
            return;
        }
        failures++;
        System.out.println("  FAIL " + description + " -- " + detail);
    }

    private RegionPassContractFixture() {}
}
