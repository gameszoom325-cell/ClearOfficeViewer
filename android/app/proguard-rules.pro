# Keep Apache POI and PdfBox classes intact
-keep class com.tom_roush.pdfbox.** { *; }
-keep class org.apache.poi.** { *; }
-dontwarn org.apache.poi.**
-dontwarn org.apache.logging.log4j.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
