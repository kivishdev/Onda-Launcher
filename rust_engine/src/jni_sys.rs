#![allow(non_camel_case_types, non_snake_case, dead_code)]

use std::ffi::{CStr, CString};
use std::os::raw::{c_char, c_void};

pub type jboolean = u8;
pub type jbyte = i8;
pub type jchar = u16;
pub type jshort = i16;
pub type jint = i32;
pub type jlong = i64;
pub type jfloat = f32;
pub type jdouble = f64;
pub type jsize = jint;

pub type jobject = *mut c_void;
pub type jclass = jobject;
pub type jstring = jobject;
pub type jarray = jobject;
pub type jfloatArray = jarray;
pub type jintArray = jarray;

pub const JNI_TRUE: jboolean = 1;
pub const JNI_FALSE: jboolean = 0;

/// Exact mirror of Android NDK r28 `struct JNINativeInterface` verified directly against `jni.h`:
/// - 167: NewStringUTF
/// - 168: GetStringUTFLength
/// - 169: GetStringUTFChars
/// - 170: ReleaseStringUTFChars
/// - 171: GetArrayLength
/// - 179: NewIntArray
/// - 181: NewFloatArray
/// - 187: GetIntArrayElements
/// - 189: GetFloatArrayElements
/// - 195: ReleaseIntArrayElements
/// - 197: ReleaseFloatArrayElements
/// - 211: SetIntArrayRegion
/// - 213: SetFloatArrayRegion
#[repr(C)]
pub struct JNINativeInterface {
    _pad0_166: [*mut c_void; 167],
    pub NewStringUTF: unsafe extern "system" fn(env: *mut JNIEnv, bytes: *const c_char) -> jstring, // 167
    pub GetStringUTFLength: unsafe extern "system" fn(env: *mut JNIEnv, string: jstring) -> jsize, // 168
    pub GetStringUTFChars: unsafe extern "system" fn(
        env: *mut JNIEnv,
        string: jstring,
        is_copy: *mut jboolean,
    ) -> *const c_char, // 169
    pub ReleaseStringUTFChars:
        unsafe extern "system" fn(env: *mut JNIEnv, string: jstring, utf: *const c_char), // 170
    pub GetArrayLength: unsafe extern "system" fn(env: *mut JNIEnv, array: jarray) -> jsize, // 171
    _pad172_178: [*mut c_void; 7],
    pub NewIntArray: unsafe extern "system" fn(env: *mut JNIEnv, len: jsize) -> jintArray, // 179
    _pad180: *mut c_void, // 180
    pub NewFloatArray: unsafe extern "system" fn(env: *mut JNIEnv, len: jsize) -> jfloatArray, // 181
    _pad182_186: [*mut c_void; 5],
    pub GetIntArrayElements: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jintArray,
        is_copy: *mut jboolean,
    ) -> *mut jint, // 187
    _pad188: *mut c_void, // 188
    pub GetFloatArrayElements: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jfloatArray,
        is_copy: *mut jboolean,
    ) -> *mut jfloat, // 189
    _pad190_194: [*mut c_void; 5],
    pub ReleaseIntArrayElements:
        unsafe extern "system" fn(env: *mut JNIEnv, array: jintArray, elems: *mut jint, mode: jint), // 195
    _pad196: *mut c_void, // 196
    pub ReleaseFloatArrayElements: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jfloatArray,
        elems: *mut jfloat,
        mode: jint,
    ), // 197
    _pad198_210: [*mut c_void; 13],
    pub SetIntArrayRegion: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jintArray,
        start: jsize,
        len: jsize,
        buf: *const jint,
    ), // 211
    _pad212: *mut c_void, // 212
    pub SetFloatArrayRegion: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jfloatArray,
        start: jsize,
        len: jsize,
        buf: *const jfloat,
    ), // 213
}

pub type JNIEnv = *const JNINativeInterface;

/// Max allowed incoming JNI string bytes to protect 2 GB RAM devices from runaway allocations.
const MAX_JNI_STRING_BYTES: usize = 2 * 1024 * 1024;
static EMPTY_CSTR: &[u8] = b"\0";

/// Decode Android ART Modified UTF-8 (including UTF-16 surrogate pairs for emojis)
/// into a valid Rust UTF-8 `String` without ever panicking.
fn decode_mutf8(bytes: &[u8]) -> String {
    let clamped = if bytes.len() > MAX_JNI_STRING_BYTES {
        &bytes[..MAX_JNI_STRING_BYTES]
    } else {
        bytes
    };
    // Fast path: valid standard UTF-8 (covers ~99% of app labels with zero extra work).
    if let Ok(s) = std::str::from_utf8(clamped) {
        return s.to_owned();
    }

    let mut out = String::with_capacity(clamped.len());
    let mut i = 0usize;
    let len = clamped.len();

    while i < len {
        let b0 = clamped[i];
        if b0 < 0x80 {
            out.push(b0 as char);
            i += 1;
        } else if (b0 & 0xE0) == 0xC0 && i + 1 < len {
            let b1 = clamped[i + 1];
            let cp = (((b0 & 0x1F) as u32) << 6) | ((b1 & 0x3F) as u32);
            out.push(char::from_u32(cp).unwrap_or('\u{FFFD}'));
            i += 2;
        } else if (b0 & 0xF0) == 0xE0 && i + 2 < len {
            let b1 = clamped[i + 1];
            let b2 = clamped[i + 2];
            let u1 = (((b0 & 0x0F) as u32) << 12)
                | (((b1 & 0x3F) as u32) << 6)
                | ((b2 & 0x3F) as u32);
            // Detect CESU-8 / Modified UTF-8 surrogate pair (two 3-byte sequences).
            if (0xD800..=0xDBFF).contains(&u1) && i + 5 < len && (clamped[i + 3] & 0xF0) == 0xE0 {
                let b3 = clamped[i + 3];
                let b4 = clamped[i + 4];
                let b5 = clamped[i + 5];
                let u2 = (((b3 & 0x0F) as u32) << 12)
                    | (((b4 & 0x3F) as u32) << 6)
                    | ((b5 & 0x3F) as u32);
                if (0xDC00..=0xDFFF).contains(&u2) {
                    let cp = 0x10000 + (((u1 - 0xD800) << 10) | (u2 - 0xDC00));
                    out.push(char::from_u32(cp).unwrap_or('\u{FFFD}'));
                    i += 6;
                    continue;
                }
            }
            out.push(char::from_u32(u1).unwrap_or('\u{FFFD}'));
            i += 3;
        } else {
            out.push('\u{FFFD}');
            i += 1;
        }
    }
    out
}

/// Safely convert a Java `jstring` into an owned Rust `String`, properly handling Modified UTF-8.
pub unsafe fn jstring_to_string(env: *mut JNIEnv, jstr: jstring) -> String {
    if env.is_null() || (*env).is_null() || jstr.is_null() {
        return String::new();
    }
    let funcs = &**env;
    let ptr = (funcs.GetStringUTFChars)(env, jstr, std::ptr::null_mut());
    if ptr.is_null() {
        return String::new();
    }
    let bytes = CStr::from_ptr(ptr).to_bytes();
    let s = decode_mutf8(bytes);
    (funcs.ReleaseStringUTFChars)(env, jstr, ptr);
    s
}

/// Safely create a Java `jstring` from a Rust `&str`.
/// Sanitizes non-ASCII/NUL bytes to guarantee Android CheckJNI never aborts on Modified UTF-8.
pub unsafe fn string_to_jstring(env: *mut JNIEnv, s: &str) -> jstring {
    if env.is_null() || (*env).is_null() {
        return std::ptr::null_mut();
    }
    let funcs = &**env;
    let sanitized: String = s
        .chars()
        .filter(|&c| c != '\0' && (c as u32) <= 0xFFFF)
        .collect();
    match CString::new(sanitized) {
        Ok(cstr) => (funcs.NewStringUTF)(env, cstr.as_ptr()),
        Err(_) => (funcs.NewStringUTF)(env, EMPTY_CSTR.as_ptr() as *const c_char),
    }
}

/// Safely copy a Rust `&[f32]` slice into an existing Java `jfloatArray` up to its capacity.
pub unsafe fn write_float_array(env: *mut JNIEnv, dest: jfloatArray, src: &[f32]) -> usize {
    if env.is_null() || (*env).is_null() || dest.is_null() || src.is_empty() {
        return 0;
    }
    let funcs = &**env;
    let cap_raw = (funcs.GetArrayLength)(env, dest);
    if cap_raw <= 0 {
        return 0;
    }
    let len = (cap_raw as usize).min(src.len()).min(i32::MAX as usize);
    if len > 0 {
        (funcs.SetFloatArrayRegion)(env, dest, 0, len as jsize, src.as_ptr());
    }
    len
}

/// Allocate and populate a new Java `jintArray` from a Rust `&[i32]` slice.
pub unsafe fn make_int_array(env: *mut JNIEnv, src: &[i32]) -> jintArray {
    if env.is_null() || (*env).is_null() {
        return std::ptr::null_mut();
    }
    let funcs = &**env;
    let len = src.len().min(i32::MAX as usize);
    let arr = (funcs.NewIntArray)(env, len as jsize);
    if !arr.is_null() && len > 0 {
        (funcs.SetIntArrayRegion)(env, arr, 0, len as jsize, src.as_ptr());
    }
    arr
}
