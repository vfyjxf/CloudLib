package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.data.lang.CloudLang;
import dev.vfyjxf.cloudlib.data.lang.DistributedLangProvider;
import dev.vfyjxf.cloudlib.data.lang.LangEntry;
import dev.vfyjxf.cloudlib.data.lang.LangFile;
import net.minecraft.data.PackOutput;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * Samples for {@code docs/kb/12-lang-keygen.md}: the distributed keygen pipeline — the generated
 * constants class, datagen authoring and the yaml forms feeding both. One small method per kb
 * sample marker.
 */
public final class LangKeygenSamples {

    private LangKeygenSamples() {}

    /** 12-lang-keygen: the generated class names a key exactly once; nested class per yaml level, one constant per leaf. */
    public static List<LangEntry> generatedConstants() {
        return List.of(CloudLang.Keys.rebuildUi, CloudLang.Keys.openDevtools, CloudLang.Ui.noContainer);
    }

    /** 12-lang-keygen: datagen authoring — one yaml per domain, game objects contribute their description id, add() lands in main.yaml. */
    public static final class ModLangProvider extends DistributedLangProvider {

        public ModLangProvider(PackOutput output) {
            super(output, "cloudlib", "en_us");
        }

        @Override
        protected void addTranslations() {
            file("blocks").add(Blocks.STONE, "Stone").add(EntityType.COW, "Cow");
            add("cloudlib.ui.tooltip", "Tooltip");
        }
    }

    /** 12-lang-keygen: a generated constant and a plain key go into the same domain file; only the yaml carries the texts. */
    public static LangFile entryIntoFile(LangFile file, String text) {
        return file.add(CloudLang.Ui.empty, text).add("cloudlib.ui.custom", text);
    }
}
