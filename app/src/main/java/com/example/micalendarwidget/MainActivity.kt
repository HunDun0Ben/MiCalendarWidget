package com.example.micalendarwidget

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val requestCode = 42

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        WidgetJob.schedule(this)
        if (!CalendarRepository.hasPermission(this)) {
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), requestCode)
        }
        show()
    }

    override fun onResume() {
        super.onResume()
        show()
    }

    private fun show() {
        val granted = CalendarRepository.hasPermission(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(44), dp(28), dp(28))
            setBackgroundColor(0xFFF7F8FA.toInt())
        }

        box.addView(TextView(this).apply {
            text = "日程小部件"
            textSize = 24f
            setTextColor(0xFF14161A.toInt())
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })

        box.addView(TextView(this).apply {
            text = if (granted) {
                "日历权限已开启。\n回到桌面长按添加「日程小部件」，点小部件上的日期可立即刷新。"
            } else {
                "需要读取日历权限，才能显示手机上的日程。"
            }
            textSize = 15f
            setTextColor(0xFF6B7280.toInt())
            setPadding(0, dp(12), 0, dp(24))
        })

        if (granted) {
            box.addView(button("打开日历") {
                startActivity(CalendarLauncher.homeIntent(this))
            })
        } else {
            box.addView(button("授予日历权限") {
                requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), requestCode)
            })
        }

        if (granted) {
            box.addView(button("刷新小部件") {
                sendBroadcast(
                    Intent(this, CalendarWidgetProvider::class.java)
                        .setAction(CalendarWidgetProvider.ACTION_REFRESH)
                )
                Toast.makeText(this, "已请求刷新", Toast.LENGTH_SHORT).show()
            })
        }

        setContentView(box)
    }

    private fun button(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener { onClick() }
        }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == this.requestCode) {
            sendBroadcast(
                Intent(this, CalendarWidgetProvider::class.java)
                    .setAction(CalendarWidgetProvider.ACTION_REFRESH)
            )
            show()
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
