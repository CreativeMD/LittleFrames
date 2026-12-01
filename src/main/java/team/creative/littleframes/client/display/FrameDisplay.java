package team.creative.littleframes.client.display;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.watermedia.api.player.MRL;
import org.watermedia.api.player.MediaPlayer;
import org.watermedia.api.player.PlayerAPI;
import org.watermedia.api.util.MediaType;

import net.minecraft.client.Minecraft;
import team.creative.creativecore.client.CreativeCoreClient;
import team.creative.creativecore.common.util.math.vec.Vec3d;
import team.creative.littleframes.common.data.LittleFrameData;
import team.creative.littleframes.mixin.MinecraftAccessor;

public class FrameDisplay {
    private static final int ACCEPTABLE_SYNC_TIME = 1000;
    
    private static final List<FrameDisplay> OPEN_DISPLAYS = new ArrayList<>();
    
    public static void tick() {
        synchronized (OPEN_DISPLAYS) {
            for (FrameDisplay display : OPEN_DISPLAYS) {
                if (Minecraft.getInstance().isPaused())
                    if (display.stream) {
                        if (display.player.playing())
                            display.player.pause(true);
                    } else if (display.player.duration() > 0 && display.player.playing())
                        display.player.pause(true);
            }
        }
    }
    
    public static void unload() {
        synchronized (OPEN_DISPLAYS) {
            for (FrameDisplay display : OPEN_DISPLAYS)
                display.free();
            OPEN_DISPLAYS.clear();
        }
    }
    
    public static FrameDisplay createVideoDisplay(Vec3d pos, LittleFrameData data) {
        FrameDisplay display = new FrameDisplay(pos, data);
        OPEN_DISPLAYS.add(display);
        return display;
    }
    
    public final MRL mrl;
    private MediaPlayer player;
    public final URI uri;
    
    private final Vec3d pos;
    private boolean stream = false;
    private volatile float lastSetVolume;
    private volatile float lastPlaybackSpeed;
    private long lastCorrectedTime = Long.MIN_VALUE;
    
    public FrameDisplay(Vec3d pos, LittleFrameData data) {
        super();
        this.pos = pos;
        this.uri = data.getURI();
        this.mrl = PlayerAPI.mrl(uri);
        mrl.subscribe(x -> {
            this.player = PlayerAPI.player(x, () -> PlayerAPI.glEngine(((MinecraftAccessor) Minecraft.getInstance()).getGameThread(), Minecraft.getInstance()),
                PlayerAPI::alEngine);
            if (player == null)
                throw new IllegalStateException("Source is unavailable or its backend failed");
            float tempVolume = getVolume(data);
            player.volume((int) tempVolume);
            lastSetVolume = tempVolume;
            lastPlaybackSpeed = (float) data.playbackSpeed;
            player.speed(lastPlaybackSpeed);
            player.repeat(data.loop);
            try {
                if (!player.start())
                    throw new IllegalStateException("Player refused to start");
            } catch (RuntimeException | Error failure) {
                player.release();
                throw failure;
            }
        });
    }
    
    public int getVolume(LittleFrameData data) {
        if (player == null)
            return 0;
        float distance = (float) pos.distance(Minecraft.getInstance().player.getPosition(CreativeCoreClient.getFrameTime()));
        if (data.minDistance > data.maxDistance) {
            float temp = data.maxDistance;
            data.maxDistance = data.minDistance;
            data.minDistance = temp;
        }
        
        float volume = data.ingameVolume();
        if (distance > data.minDistance)
            if (distance > data.maxDistance)
                volume = 0;
            else
                volume *= 1 - ((distance - data.minDistance) / (data.maxDistance - data.minDistance));
        return (int) (volume * 100F);
    }
    
    public void tick(LittleFrameData data, boolean playing) {
        if (player == null)
            return;
        
        float volume = getVolume(data);
        if (volume != lastSetVolume) {
            player.volume((int) volume);
            lastSetVolume = volume;
        }
        
        float speed = (float) data.playbackSpeed;
        if (speed != lastPlaybackSpeed) {
            player.speed(speed);
            lastPlaybackSpeed = speed;
        }
        
        if (player.canPlay()) {
            boolean realPlaying = playing && !Minecraft.getInstance().isPaused();
            
            if (player.repeat() != data.loop)
                player.repeat(data.loop);
            long tickTime = 50;
            stream = player.live();
            if (stream) {
                if (player.playing() != realPlaying)
                    player.pause(!realPlaying);
            } else {
                if (player.duration() > 0) {
                    if (player.playing() != realPlaying)
                        player.pause(!realPlaying);
                    
                    if (player.canSeek()) {
                        long time = (long) ((data.tick * tickTime + (realPlaying ? (long) (CreativeCoreClient.getFrameTime() * tickTime) : 0)) * lastPlaybackSpeed);
                        if (time > player.time() && data.loop) {
                            long mediaDuration = player.source().metadata() != null ? player.source().metadata().durationMs() : 0;
                            time = (time == 0 || mediaDuration == 0) ? 0 : Math.floorMod(time, mediaDuration);
                        }
                        if (Math.abs(time - player.time()) > ACCEPTABLE_SYNC_TIME && Math.abs(time - lastCorrectedTime) > ACCEPTABLE_SYNC_TIME) {
                            lastCorrectedTime = time;
                            player.seek(time);
                        }
                    }
                }
            }
        }
    }
    
    public void free() {
        if (player != null) {
            var tempPlayer = player;
            tempPlayer.release();
        }
    }
    
    public void release() {
        free();
        synchronized (OPEN_DISPLAYS) {
            OPEN_DISPLAYS.remove(this);
        }
    }
    
    public long texture() {
        return player.texture();
    }
    
    public void pause(LittleFrameData data, boolean playing) {
        if (player == null)
            return;
        player.seek(data.tick * 50L);
        player.pause();
    }
    
    public void resume(LittleFrameData data, boolean playing) {
        if (player == null)
            return;
        player.seek(data.tick * 50L);
        player.pause(false);
    }
    
    public int getWidth() {
        return player.width();
    }
    
    public int getHeight() {
        return player.height();
    }
    
    public boolean canTick() {
        return (player != null && player.canPlay());
    }
    
    public void reload() {
        mrl.reload();
    }
    
    public boolean ready() {
        return player != null;
    }
    
    public boolean isVideo() {
        return player != null && player.source().type() == MediaType.VIDEO;
    }
}