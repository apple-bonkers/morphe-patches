package app.applepatches.extension.applemusic.discord;

import app.applepatches.extension.applemusic.discord.IRpcCallback;
import app.applepatches.extension.applemusic.discord.IRpcConnection;

@Descriptor(value="com.discord.socialsdk.rpc.IDiscordRpcService")
interface IRpcService {
    IRpcConnection connect(long applicationId, String version, IRpcCallback callback);
}
