package com.openreader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test

class ShelfTest {
    @Test fun launcher() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = app.packageManager
        val launch = requireNotNull(pm.getLaunchIntentForPackage(app.packageName))
        val icon = pm.getActivityIcon(launch) as AdaptiveIconDrawable
        val bitmap = Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888)
        icon.setBounds(0,0,512,512)
        icon.draw(Canvas(bitmap))
        fun expect(x:Int,y:Int, color:String) {
            val actual = bitmap.getPixel(x,y)
            check(actual == Color.parseColor(color)) { "$x $y ${actual.toUInt().toString(16)}" }
        }
        expect(256,100,"#192E29")
        expect(140,240,"#EEE8D9")
        expect(220,160,"#EEE8D9")
        expect(330,250,"#9DDBCB")
        for (x in 112..400) expect(x,378,"#EEE8D9")
        if (android.os.Build.VERSION.SDK_INT >= 33) checkNotNull(icon.monochrome)
    }
}
