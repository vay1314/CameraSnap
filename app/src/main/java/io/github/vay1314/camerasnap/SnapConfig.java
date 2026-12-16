package io.github.vay1314.camerasnap;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;

final class SnapConfig {
    static final String PACKAGE = "io.github.vay1314.camerasnap";
    static final Uri URI = Uri.parse("content://" + PACKAGE + ".config/state");
    static final int OFF = 0, PHOTO = 1, VIDEO = 2;
    static final String DIAGNOSTICS_ENABLED = "diagnostics_enabled";
    static final String ACTION_START = PACKAGE + ".START";
    static final String ACTION_STOP = PACKAGE + ".STOP";

    static final long MAX_SESSION_MS = 3_600_000;

    static final int HOLD_DOWN = ShortcutOptions.HOLD_DOWN, TOGGLE_UP = ShortcutOptions.TOGGLE_UP,
            TOGGLE_DOWN = ShortcutOptions.TOGGLE_DOWN;
    final int shortcut;
    final ShortcutScope shortcutScope;
    final int holdDownMs, toggleUpMs, toggleDownMs;
    final String videoSize;
    final int videoFps;
    final int mode;
    final int photoVibration;
    final String cameraId;
    final String savePath;
    final String saveTree;
    final String saveTreeName;
    final String photoFormat;
    final String photoSize;

    SnapConfig(int mode, String cameraId, String savePath, String saveTree, String saveTreeName) {
        this(mode, cameraId, savePath, saveTree, saveTreeName, PhotoOptions.JPEG, "");
    }

    SnapConfig(int mode, String cameraId, String savePath, String saveTree, String saveTreeName,
            String photoFormat, String photoSize) {
        this(mode, cameraId, savePath, saveTree, saveTreeName, photoFormat, photoSize, PhotoFeedback.EVERY);
    }

    SnapConfig(int mode, String cameraId, String savePath, String saveTree, String saveTreeName,
            String photoFormat, String photoSize, int photoVibration) {
        this(mode, cameraId, savePath, saveTree, saveTreeName, photoFormat, photoSize, photoVibration, "", HOLD_DOWN);
    }

    SnapConfig(int mode, String cameraId, String savePath, String saveTree, String saveTreeName,
            String photoFormat, String photoSize, int photoVibration, String videoSize, int shortcut) {
        this(mode, cameraId, savePath, saveTree, saveTreeName, photoFormat, photoSize, photoVibration,
                videoSize, shortcut, VideoOptions.DEFAULT_FPS);
    }

    SnapConfig(int mode, String cameraId, String savePath, String saveTree, String saveTreeName,
            String photoFormat, String photoSize, int photoVibration, String videoSize, int shortcut, int videoFps) {
        this(mode, cameraId, savePath, saveTree, saveTreeName, photoFormat, photoSize, photoVibration,
                videoSize, shortcut, videoFps, 0, 1000, 1000);
    }

    SnapConfig(int mode, String cameraId, String savePath, String saveTree, String saveTreeName,
            String photoFormat, String photoSize, int photoVibration, String videoSize, int shortcut, int videoFps,
            int holdDownMs, int toggleUpMs, int toggleDownMs) {
        this(mode, cameraId, savePath, saveTree, saveTreeName, photoFormat, photoSize, photoVibration,
                videoSize, shortcut, videoFps, holdDownMs, toggleUpMs, toggleDownMs, ShortcutScope.DEFAULT);
    }

    SnapConfig(int mode, String cameraId, String savePath, String saveTree, String saveTreeName,
            String photoFormat, String photoSize, int photoVibration, String videoSize, int shortcut, int videoFps,
            int holdDownMs, int toggleUpMs, int toggleDownMs, ShortcutScope shortcutScope) {
        this.shortcutScope = shortcutScope;
        this.holdDownMs = ShortcutOptions.duration(HOLD_DOWN, holdDownMs);
        this.toggleUpMs = ShortcutOptions.duration(TOGGLE_UP, toggleUpMs);
        this.toggleDownMs = ShortcutOptions.duration(TOGGLE_DOWN, toggleDownMs);
        this.videoFps = videoFps >= 24 && videoFps <= 60 ? videoFps : VideoOptions.DEFAULT_FPS;
        this.videoSize = videoSize == null ? "" : videoSize;
        this.shortcut = ShortcutOptions.normalize(shortcut);
        this.photoVibration = PhotoFeedback.normalize(photoVibration);
        this.mode = mode == PHOTO || mode == VIDEO ? mode : OFF;
        this.cameraId = cameraId == null ? "" : cameraId;
        this.savePath = MediaSavePath.orDefault(savePath);
        this.saveTree = saveTree == null ? "" : saveTree;
        this.saveTreeName = saveTreeName == null ? "" : saveTreeName;
        this.photoFormat = PhotoOptions.format(photoFormat);
        this.photoSize = photoSize == null ? "" : photoSize;
    }

    int shortcutDuration(int option) {
        return switch (ShortcutOptions.normalize(option)) {
            case TOGGLE_UP -> toggleUpMs;
            case TOGGLE_DOWN -> toggleDownMs;
            default -> holdDownMs;
        };
    }

    AppText destinationText() {
        if (saveTree.isEmpty()) return AppText.of(R.string.plain_text, savePath);
        try {
            Uri tree = Uri.parse(saveTree);
            if ("com.android.externalstorage.documents".equals(tree.getAuthority())) {
                String id = DocumentsContract.getTreeDocumentId(tree);
                int separator = id.indexOf(':');
                if (separator > 0) {
                    String volume = id.substring(0, separator);
                    String path = id.substring(separator + 1);
                    if ("primary".equals(volume)) return path.isEmpty() ? AppText.of(R.string.internal_storage) : AppText.of(R.string.plain_text, path);
                    if ("home".equals(volume)) return AppText.of(R.string.plain_text, path.isEmpty() ? "Documents/" : "Documents/" + path);
                    return AppText.of(R.string.storage_card, volume, path);
                }
            }
        } catch (RuntimeException ignored) { }
        return saveTreeName.isEmpty() ? AppText.of(R.string.selected_folder) : AppText.of(R.string.selected_folder_name, saveTreeName);
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("snap_config_v2", Context.MODE_PRIVATE);
    }

    static SnapConfig read(Context context) {
        SharedPreferences pref = prefs(context);
        return new SnapConfig(pref.getInt("mode", OFF), pref.getString("camera_id", ""),
                pref.getString("save_path", MediaSavePath.DEFAULT),
                pref.getString("save_tree", ""), pref.getString("save_tree_name", ""),
                pref.getString("photo_format", PhotoOptions.JPEG), pref.getString("photo_size", ""), pref.getInt("photo_vibration", PhotoFeedback.EVERY),
                pref.getString("video_size", ""), pref.getInt("shortcut", HOLD_DOWN), pref.getInt("video_fps", VideoOptions.DEFAULT_FPS),
                pref.getInt(ShortcutOptions.durationKey(HOLD_DOWN), 0),
                pref.getInt(ShortcutOptions.durationKey(TOGGLE_UP), 1000),
                pref.getInt(ShortcutOptions.durationKey(TOGGLE_DOWN), 1000),
                new ShortcutScope(pref.getBoolean(ShortcutScope.SCREEN_OFF_KEY, true),
                        pref.getBoolean(ShortcutScope.SCREEN_ON_KEY, true)));
    }

    static SnapConfig fromBundle(Bundle bundle) {
        return bundle == null ? new SnapConfig(OFF, "", MediaSavePath.DEFAULT, "", "") :
                new SnapConfig(bundle.getInt("mode", OFF), bundle.getString("camera_id", ""),
                        bundle.getString("save_path", MediaSavePath.DEFAULT),
                        bundle.getString("save_tree", ""), bundle.getString("save_tree_name", ""),
                        bundle.getString("photo_format", PhotoOptions.JPEG), bundle.getString("photo_size", ""), bundle.getInt("photo_vibration", PhotoFeedback.EVERY),
                        bundle.getString("video_size", ""), bundle.getInt("shortcut", HOLD_DOWN), bundle.getInt("video_fps", VideoOptions.DEFAULT_FPS),
                        bundle.getInt(ShortcutOptions.durationKey(HOLD_DOWN), 0),
                        bundle.getInt(ShortcutOptions.durationKey(TOGGLE_UP), 1000),
                        bundle.getInt(ShortcutOptions.durationKey(TOGGLE_DOWN), 1000),
                        new ShortcutScope(bundle.getBoolean(ShortcutScope.SCREEN_OFF_KEY, true),
                                bundle.getBoolean(ShortcutScope.SCREEN_ON_KEY, true)));
    }

    Bundle toBundle() {
        Bundle bundle = new Bundle();
        bundle.putInt("video_fps", videoFps);
        bundle.putInt("shortcut", shortcut);
        bundle.putBoolean(ShortcutScope.SCREEN_OFF_KEY, shortcutScope.screenOff);
        bundle.putBoolean(ShortcutScope.SCREEN_ON_KEY, shortcutScope.screenOn);
        bundle.putInt(ShortcutOptions.durationKey(HOLD_DOWN), holdDownMs);
        bundle.putInt(ShortcutOptions.durationKey(TOGGLE_UP), toggleUpMs);
        bundle.putInt(ShortcutOptions.durationKey(TOGGLE_DOWN), toggleDownMs);
        bundle.putString("video_size", videoSize);
        bundle.putInt("mode", mode);
        bundle.putString("camera_id", cameraId);
        bundle.putString("save_path", savePath);
        bundle.putString("save_tree", saveTree);
        bundle.putString("save_tree_name", saveTreeName);
        bundle.putString("photo_format", photoFormat);
        bundle.putString("photo_size", photoSize);
        bundle.putInt("photo_vibration", photoVibration);
        return bundle;
    }

    static void status(Context context, int resource, Object... arguments) {
        status(context, AppText.of(resource, arguments));
    }

    static void status(Context context, AppText text) {
        try {
            prefs(context).edit().putString("status_v2", text.encode(context).toString()).remove("status").apply();
        } catch (org.json.JSONException e) {
            android.util.Log.w(HookEntry.TAG, "Cannot encode capture status", e);
        }
    }

    static String statusText(Context context) {
        context = AppLanguage.wrap(context);
        SharedPreferences pref = prefs(context);
        String value = pref.getString("status_v2", "");
        if (value == null || value.isEmpty())
            return context.getString(pref.contains("status") ? R.string.status_unavailable : R.string.not_captured);
        try { return AppText.decode(context, new org.json.JSONObject(value)).render(context); }
        catch (org.json.JSONException | RuntimeException e) { return context.getString(R.string.status_unavailable); }
    }
}
