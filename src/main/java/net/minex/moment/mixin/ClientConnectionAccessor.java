package net.minex.moment.mixin;

import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the replay connection bind its listener without a live channel write round-trip. */
@Mixin(Connection.class)
public interface ClientConnectionAccessor {
	@Accessor("packetListener")
	void moment$setPacketListener(@Nullable PacketListener listener);

	@Accessor("channel")
	Channel moment$getChannel();
}
