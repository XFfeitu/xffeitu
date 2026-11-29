# 家庭自用，混淆已关闭（minifyEnabled false）
# 保留入口 Activity / Service / Receiver，避免将来开启混淆时被裁剪
-keep class com.kidsguard.tv.** { *; }
