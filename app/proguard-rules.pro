# ANT-COM ProGuard / R8 Rules
# Keep protocol models and future BLE/Room contracts cleanly when minification is enabled.
-keep class com.senmay.antcom.core.protocol.** { *; }

