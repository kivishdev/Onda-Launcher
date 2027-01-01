mod engine;
mod index;
mod jni_sys;
mod layout;
mod physics;

use std::sync::Mutex;

use engine::{OndaEngine, ENGINE_VERSION};
use jni_sys::{
    jboolean, jclass, jfloat, jfloatArray, jint, jintArray, jlong, jstring, jstring_to_string,
    make_int_array, string_to_jstring, write_float_array, JNIEnv, JNI_FALSE, JNI_TRUE,
};
use physics::sanitize;

struct EngineHandle(Mutex<OndaEngine>);

#[inline]
unsafe fn with_engine<R>(handle: jlong, f: impl FnOnce(&mut OndaEngine) -> R) -> Option<R> {
    if handle == 0 {
        return None;
    }
    let wrapper = &*(handle as *const EngineHandle);
    let mut guard = wrapper.0.lock().unwrap_or_else(|e| e.into_inner());
    Some(f(&mut guard))
}

#[cfg(target_arch = "aarch64")]
const ARCH_LABEL: &str = "arm64-v8a";
#[cfg(target_arch = "arm")]
const ARCH_LABEL: &str = "armeabi-v7a";
#[cfg(target_arch = "x86_64")]
const ARCH_LABEL: &str = "x86_64";
#[cfg(target_arch = "x86")]
const ARCH_LABEL: &str = "x86";
#[cfg(not(any(
    target_arch = "aarch64",
    target_arch = "arm",
    target_arch = "x86_64",
    target_arch = "x86"
)))]
const ARCH_LABEL: &str = "unknown";

// Package: com.example.engine
// Class:   OndaNativeBridge

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeCreate(
    _env: *mut JNIEnv,
    _class: jclass,
) -> jlong {
    let boxed = Box::new(EngineHandle(Mutex::new(OndaEngine::new())));
    Box::into_raw(boxed) as jlong
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeDestroy(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
) {
    if handle != 0 {
        let _ = Box::from_raw(handle as *mut EngineHandle);
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeGetVersion(
    env: *mut JNIEnv,
    _class: jclass,
) -> jstring {
    string_to_jstring(env, ENGINE_VERSION)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeGetAbiInfo(
    env: *mut JNIEnv,
    _class: jclass,
) -> jstring {
    let info = format!("libonda_engine.so ({})", ARCH_LABEL);
    string_to_jstring(env, &info)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeIndexApps(
    env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    packed_apps: jstring,
    favorites_csv: jstring,
    hidden_csv: jstring,
) -> jint {
    let packed = jstring_to_string(env, packed_apps);
    let favs = jstring_to_string(env, favorites_csv);
    let hidden = jstring_to_string(env, hidden_csv);
    with_engine(handle, |eng| {
        let count = eng.index.index_packed(&packed, &favs, &hidden);
        eng.recompute_max_scroll();
        count as jint
    })
    .unwrap_or(0)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeSetFavoritesAndHidden(
    env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    favorites_csv: jstring,
    hidden_csv: jstring,
) -> jint {
    let favs = jstring_to_string(env, favorites_csv);
    let hidden = jstring_to_string(env, hidden_csv);
    with_engine(handle, |eng| {
        let visible = eng.index.update_flags(&favs, &hidden);
        eng.recompute_max_scroll();
        visible as jint
    })
    .unwrap_or(0)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeRecordLaunch(
    env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    package_name: jstring,
    timestamp_ms: jlong,
) {
    let pkg = jstring_to_string(env, package_name);
    with_engine(handle, |eng| {
        eng.index.record_launch(&pkg, timestamp_ms);
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeConfigureViewport(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    width_px: jfloat,
    height_px: jfloat,
    density: jfloat,
    row_height_px: jfloat,
    top_inset_px: jfloat,
    bottom_inset_px: jfloat,
    rail_top_px: jfloat,
    rail_bottom_px: jfloat,
) {
    with_engine(handle, |eng| {
        eng.configure_viewport(
            width_px,
            height_px,
            density,
            row_height_px,
            top_inset_px,
            bottom_inset_px,
            rail_top_px,
            rail_bottom_px,
        );
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeSetPhysicsPreset(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    preset_index: jint,
) {
    with_engine(handle, |eng| {
        eng.physics.apply_preset(preset_index);
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeSetScrollOffsetTarget(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    target_y: jfloat,
) {
    with_engine(handle, |eng| {
        let max_s = sanitize(eng.physics.max_scroll, 0.0).max(0.0);
        eng.physics.scroll.set_target(sanitize(target_y, 0.0).clamp(0.0, max_s));
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeSnapScrollOffset(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    scroll_y: jfloat,
) {
    with_engine(handle, |eng| {
        let max_s = sanitize(eng.physics.max_scroll, 0.0).max(0.0);
        eng.physics.scroll.snap(sanitize(scroll_y, 0.0).clamp(0.0, max_s));
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeOnTouchDown(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    x: jfloat,
    y: jfloat,
    zone: jint,
    timestamp_ms: jlong,
) {
    with_engine(handle, |eng| {
        eng.on_touch_down(x, y, zone, timestamp_ms);
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeOnTouchMove(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    x: jfloat,
    y: jfloat,
    timestamp_ms: jlong,
) -> jint {
    with_engine(handle, |eng| eng.on_touch_move(x, y, timestamp_ms)).unwrap_or(0)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeOnTouchUp(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    x: jfloat,
    y: jfloat,
    timestamp_ms: jlong,
) -> jint {
    with_engine(handle, |eng| eng.on_touch_up(x, y, timestamp_ms)).unwrap_or(0)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeOnTouchCancel(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
) {
    with_engine(handle, |eng| eng.on_touch_cancel());
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeJumpToBucket(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    bucket_index: jint,
) -> jint {
    with_engine(handle, |eng| eng.scroll_to_bucket(bucket_index.max(0) as usize)).unwrap_or(0)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeTriggerAppOpen(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    anchor_y: jfloat,
) {
    with_engine(handle, |eng| {
        eng.physics.app_open_anchor_y = sanitize(anchor_y, eng.physics.viewport_height * 0.5);
        eng.physics.app_open.set_target(1.0);
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeTriggerAppClose(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
) {
    with_engine(handle, |eng| {
        eng.physics.app_open.set_target(0.0);
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeSetSearchOpen(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    open: jboolean,
) {
    with_engine(handle, |eng| {
        eng.physics.search_progress.set_target(if open != 0 { 1.0 } else { 0.0 });
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeStepFrame(
    env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    dt_seconds: jfloat,
    out_state: jfloatArray,
) -> jboolean {
    let result = with_engine(handle, |eng| eng.step_frame(dt_seconds));
    if let Some((active, snapshot)) = result {
        write_float_array(env, out_state, &snapshot);
        if active {
            JNI_TRUE
        } else {
            JNI_FALSE
        }
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeComputeAppLayouts(
    env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    count: jint,
    mode: jint,
    out_transforms: jfloatArray,
) -> jint {
    with_engine(handle, |eng| {
        let mut buf = std::mem::take(&mut eng.app_layout_buf);
        let safe_count = count.clamp(0, 4096) as usize;
        let n = eng.layout.compute_app_layouts(
            safe_count,
            mode,
            eng.physics.scroll.value,
            eng.physics.wave_progress.value,
            eng.physics.wave_focus_y.value,
            eng.physics.app_open.value,
            eng.physics.search_progress.value,
            eng.physics.app_open_anchor_y,
            &mut buf,
        );
        write_float_array(env, out_transforms, &buf);
        eng.app_layout_buf = buf;
        n as jint
    })
    .unwrap_or(0)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeComputeRailLayouts(
    env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    out_rail: jfloatArray,
) -> jint {
    with_engine(handle, |eng| {
        let mut buf = std::mem::take(&mut eng.rail_layout_buf);
        let n = eng.layout.compute_rail_layouts(
            &eng.index.buckets,
            eng.physics.wave_progress.value,
            eng.physics.wave_focus_y.value,
            eng.active_bucket,
            &mut buf,
        );
        write_float_array(env, out_rail, &buf);
        eng.rail_layout_buf = buf;
        n as jint
    })
    .unwrap_or(0)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeSearchApps(
    env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    query: jstring,
) -> jintArray {
    let q = jstring_to_string(env, query);
    let ids = with_engine(handle, |eng| eng.index.search(&q)).unwrap_or_default();
    make_int_array(env, &ids)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeGetFilteredIds(
    env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    mode: jint,
) -> jintArray {
    let ids = with_engine(handle, |eng| eng.index.filtered_ids(mode)).unwrap_or_default();
    make_int_array(env, &ids)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeGetBucketMeta(
    env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
) -> jintArray {
    let meta = with_engine(handle, |eng| eng.index.bucket_meta_packed()).unwrap_or_default();
    make_int_array(env, &meta)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeGetTelemetry(
    env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
    out_stats: jfloatArray,
) {
    if let Some(stats) = with_engine(handle, |eng| eng.telemetry_snapshot()) {
        write_float_array(env, out_stats, &stats);
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_example_engine_OndaNativeBridge_nativeGetActiveBucket(
    _env: *mut JNIEnv,
    _class: jclass,
    handle: jlong,
) -> jint {
    with_engine(handle, |eng| eng.active_bucket as jint).unwrap_or(0)
}
