package app.applepatches.extension.applemusic.lyrics;

/**
 * Bridge implemented by {@code PlayerLyricsViewFragment} via {@code LyricsScrollSyncPatch}
 * so scroll/sync recovery logic avoids runtime reflection on obfuscated Apple Music members.
 */
public interface LyricsScrollHost {
    boolean applepatchesIsSyncedLyrics();

    boolean applepatchesIsPlaying();

    long applepatchesPlaybackPositionMs();

    boolean applepatchesIsUiActive();

    int applepatchesScrollState();

    int applepatchesFirstVisiblePosition();

    int applepatchesLastVisiblePosition();

    int applepatchesActiveLineStart();

    int applepatchesActiveLineEnd();

    boolean applepatchesIsScrolledAway();

    boolean applepatchesIsSharePending();

    boolean applepatchesIsPossibleShare();

    void applepatchesClearSharePending();

    void applepatchesClearShareLock();

    void applepatchesSetScrolledAway(boolean scrolledAway);

    void applepatchesSetForceSync(boolean forceSync);

    void applepatchesSnapToSyncedPosition(int adapterPosition, int activeLineEnd, boolean setForceSync);

    void applepatchesEnsureLyricsTimerRunning();

    int applepatchesLineToAdapterPosition(int lineIndex);

    int applepatchesAdapterItemCount();

    int applepatchesAdapterItemViewType(int position);

    int applepatchesPlaybackLineIndex();

    boolean applepatchesIsAlignedNearTop(int adapterPosition);
}
