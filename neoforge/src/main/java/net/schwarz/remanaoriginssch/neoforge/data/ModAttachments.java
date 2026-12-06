package net.schwarz.remanaoriginssch.neoforge.data;

import java.util.function.Supplier;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

public final class ModAttachments {
    public static final DeferredRegister<AttachmentType<?>> REGISTRY =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, Remanaoriginssch.MOD_ID);

    public static final Supplier<AttachmentType<IronFlowData>> IRON_FLOW = REGISTRY.register("iron_flow",
            () -> AttachmentType.serializable(IronFlowData::new).copyOnDeath().build());
    public static final Supplier<AttachmentType<LakSonData>> LAK_SON = REGISTRY.register("lak_son",
            () -> AttachmentType.serializable(LakSonData::new).copyOnDeath().build());
    public static final Supplier<AttachmentType<AnonData>> ANON = REGISTRY.register("anon",
            () -> AttachmentType.serializable(AnonData::new).copyOnDeath().build());

    private ModAttachments() {}
}
