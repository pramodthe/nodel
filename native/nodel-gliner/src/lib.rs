//! Nodel's bridge to gliner-rs (Apache-2.0): loads a GLiNER2.5 checkpoint folder and finds the entities of a text.
//! Kotlin side: `app.brain2.core.ai.Gliner`. Errors come back as Java exceptions, never as a crash.

use candle_core::{DType, Device};
use gliner_rs::{ExtractOptions, Schema, GLiNER2};
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jfloat, jlong, jstring};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};

fn throw(env: &mut JNIEnv, msg: String) {
    let _ = env.throw_new("java/lang/IllegalStateException", msg);
}

/// Loads the checkpoint in `dir` (config.json, encoder_config/config.json, tokenizer.json, model.safetensors).
/// Returns a handle for `nativeEntities` and `nativeFree`; 0 after throwing if it can't load.
#[no_mangle]
pub extern "system" fn Java_app_brain2_core_ai_Gliner_nativeLoad(mut env: JNIEnv, _c: JClass, dir: JString, fp16: jboolean) -> jlong {
    let dir: String = match env.get_string(&dir) { Ok(s) => s.into(), Err(e) => { throw(&mut env, e.to_string()); return 0 } };
    let dtype = if fp16 != 0 { DType::F16 } else { DType::F32 };
    match catch_unwind(|| GLiNER2::load(&dir, &Device::Cpu, dtype)) {
        Ok(Ok(m)) => Box::into_raw(Box::new(m)) as jlong,
        Ok(Err(e)) => { throw(&mut env, format!("{e:#}")); 0 }
        Err(_) => { throw(&mut env, "gliner panicked while loading".into()); 0 }
    }
}

/// Finds the entities of `text` for `labels_json`, a JSON object of label → description. Returns gliner-rs's JSON:
/// {"entities": {"PERSON": [{"text": "Rosa", "confidence": 0.99, "start": 4, "end": 8}], ...}}.
#[no_mangle]
pub extern "system" fn Java_app_brain2_core_ai_Gliner_nativeEntities(mut env: JNIEnv, _c: JClass, handle: jlong, text: JString,
                                                                       labels_json: JString, threshold: jfloat) -> jstring {
    if handle == 0 { throw(&mut env, "gliner model not loaded".into()); return std::ptr::null_mut() }
    let model = unsafe { &*(handle as *const GLiNER2) };
    let text: String = match env.get_string(&text) { Ok(s) => s.into(), Err(e) => { throw(&mut env, e.to_string()); return std::ptr::null_mut() } };
    let labels: String = match env.get_string(&labels_json) { Ok(s) => s.into(), Err(e) => { throw(&mut env, e.to_string()); return std::ptr::null_mut() } };
    let labels: serde_json::Map<String, serde_json::Value> = match serde_json::from_str(&labels) {
        Ok(m) => m, Err(e) => { throw(&mut env, format!("labels: {e}")); return std::ptr::null_mut() } };
    let schema = labels.iter().fold(Schema::new(), |s, (name, desc)| match desc.as_str() {
        Some(d) if !d.is_empty() => s.entity_with_description(name.clone(), d),
        _ => s.entities([name.clone()]),
    });
    let opts = ExtractOptions { threshold, include_confidence: true, include_spans: true, ..Default::default() };
    match catch_unwind(AssertUnwindSafe(|| model.extract(&text, &schema, &opts))) {
        Ok(Ok(v)) => env.new_string(v.to_string()).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut()),
        Ok(Err(e)) => { throw(&mut env, format!("{e:#}")); std::ptr::null_mut() }
        Err(_) => { throw(&mut env, "gliner panicked while extracting".into()); std::ptr::null_mut() }
    }
}

/// Frees a handle from `nativeLoad`.
#[no_mangle]
pub extern "system" fn Java_app_brain2_core_ai_Gliner_nativeFree(_env: JNIEnv, _c: JClass, handle: jlong) {
    if handle != 0 { unsafe { drop(Box::from_raw(handle as *mut GLiNER2)) } }
}
