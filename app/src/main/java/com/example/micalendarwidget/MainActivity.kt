package com.example.micalendarwidget

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : Activity() {
    private val requestCode = 42
    private var renderedGranted: Boolean? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        configureSystemBars()
        WidgetJob.scheduleIfNeeded(this)
        if (!CalendarRepository.hasPermission(this)) {
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), requestCode)
        }
    }

    override fun onResume() {
        super.onResume()
        val granted = CalendarRepository.hasPermission(this)
        val previous = renderedGranted
        if (previous != null && previous != granted) {
            requestWidgetRefresh()
        }
        show(granted)
    }

    private fun configureSystemBars() {
        val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isNight
        controller.isAppearanceLightNavigationBars = !isNight
    }

    private fun show(granted: Boolean) {
        if (renderedGranted == granted) return
        renderedGranted = granted

        val appBg = color(R.color.app_bg)
        val cardBg = color(R.color.app_card_bg)
        val cardBorder = color(R.color.app_card_border)
        val textPrimary = color(R.color.widget_text)
        val textMuted = color(R.color.widget_muted)
        val accent = color(R.color.widget_accent)
        val secondaryBg = color(R.color.app_secondary_btn_bg)
        val secondaryText = color(R.color.app_secondary_btn_text)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(appBg)
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(dp(20) + bars.left, dp(24) + bars.top, dp(20) + bars.right, dp(24) + bars.bottom)
            insets
        }

        root.addView(TextView(this).apply {
            text = "日程小部件"
            textSize = 26f
            setTextColor(textPrimary)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })

        root.addView(TextView(this).apply {
            text = if (granted) {
                "日历权限已开启，回到桌面长按可添加「日程小部件」。"
            } else {
                "需要读取日历权限，才能在桌面显示手机上的日程。"
            }
            textSize = 14f
            setTextColor(textMuted)
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(8), 0, dp(20))
        })

        // 实时样式预览容器
        val preview = LayoutInflater.from(this).inflate(R.layout.widget_calendar_preview, root, false)
        preview.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(20) }
        root.addView(preview)

        // 控制卡片
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(cardBg, dp(20), cardBorder, dp(1))
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }

        card.addView(TextView(this).apply {
            text = if (granted) "权限状态 · 已开启" else "权限状态 · 未开启"
            textSize = 13f
            setTextColor(if (granted) accent else textMuted)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
        })

        card.addView(TextView(this).apply {
            text = if (granted) {
                "点击小部件日期可跳转对应日历，点击日程可打开详情，点击右上角 ＋ 可新建日程。"
            } else {
                "仅申请只读日历权限，不会修改或上传你的日程数据。"
            }
            textSize = 13f
            setTextColor(textMuted)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, 0, 0, dp(16))
        })

        if (granted) {
            card.addView(actionButton("打开日历", accent, Color.WHITE) {
                startActivity(CalendarLauncher.homeIntent(this))
            })
            card.addView(actionButton("刷新小部件", secondaryBg, secondaryText, topMarginDp = 10) {
                requestWidgetRefresh()
                Toast.makeText(this, "已请求刷新", Toast.LENGTH_SHORT).show()
            })
        } else {
            card.addView(actionButton("授予日历权限", accent, Color.WHITE) {
                requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), requestCode)
            })
        }

        root.addView(card)
        scroll.addView(root)
        setContentView(scroll)
        ViewCompat.requestApplyInsets(root)
    }

    private fun requestWidgetRefresh() {
        sendBroadcast(
            Intent(this, CalendarWidgetProvider::class.java)
                .setAction(CalendarWidgetProvider.ACTION_REFRESH)
        )
    }

    private fun actionButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        topMarginDp: Int = 0,
        onClick: () -> Unit
    ): View = TextView(this).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(textColor)
        background = roundedDrawable(bgColor, dp(14))
        setPadding(dp(16), dp(13), dp(16), dp(13))
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(topMarginDp) }
        setOnClickListener { onClick() }
    }

    private fun roundedDrawable(
        fillColor: Int,
        radiusPx: Int,
        strokeColor: Int? = null,
        strokeWidthPx: Int = 0
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx.toFloat()
        setColor(fillColor)
        if (strokeColor != null && strokeWidthPx > 0) {
            setStroke(strokeWidthPx, strokeColor)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == this.requestCode) {
            requestWidgetRefresh()
        }
    }

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
