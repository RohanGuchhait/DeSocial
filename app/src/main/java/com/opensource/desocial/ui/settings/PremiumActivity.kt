package com.opensource.desocial.ui.settings

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.databinding.ActivityPremiumBinding
import com.opensource.desocial.util.PremiumBilling
import com.opensource.desocial.util.formatPauseDuration

class PremiumActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPremiumBinding
    private lateinit var prefs: AppPrefs
    private var activeToast: Toast? = null
    private val handler = Handler(Looper.getMainLooper())
    private val trialRefresh = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            renderState()
            if (prefs.isActiveRecoveryPreviewActive()) {
                handler.postDelayed(this, 1000L)
            }
        }
    }

    private val billingListener: () -> Unit = {
        if (!isFinishing && !isDestroyed) {
            renderState()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPremiumBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        prefs = AppPrefs(this)
        binding.btnBack.setOnClickListener { finish() }

        binding.btnPremiumInfo.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.premium_title)
                .setMessage(R.string.premium_timer_note)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }

        binding.btnStartPreview.setOnClickListener {
            if (prefs.startActiveRecoveryPreview()) {
                prefs.setActiveRecoveryEnabled(true)
                showToast(getString(R.string.premium_preview_started))
                renderState()
                scheduleTrialRefreshIfNeeded()
            }
        }

        binding.btnSubscribe.setOnClickListener {
            if (prefs.hasActiveSubscription) {
                PremiumBilling.openManageSubscription(this)
            } else {
                PremiumBilling.launchPurchase(this) {
                    if (!isFinishing && !isDestroyed) {
                        showToast(getString(R.string.premium_billing_unavailable))
                    }
                }
            }
        }

        binding.btnRestorePurchase.setOnClickListener {
            PremiumBilling.refresh(this) { restored ->
                if (isFinishing || isDestroyed) return@refresh
                showToast(
                    getString(
                        if (restored) R.string.premium_restore_found else R.string.premium_restore_none,
                    ),
                )
                renderState()
            }
        }

        renderState()
    }

    override fun onStart() {
        super.onStart()
        PremiumBilling.addListener(billingListener)
        PremiumBilling.refresh(this)
        renderState()
        scheduleTrialRefreshIfNeeded()
    }

    override fun onStop() {
        super.onStop()
        PremiumBilling.removeListener(billingListener)
        handler.removeCallbacks(trialRefresh)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(trialRefresh)
        activeToast?.cancel()
        activeToast = null
    }

    private fun scheduleTrialRefreshIfNeeded() {
        handler.removeCallbacks(trialRefresh)
        if (prefs.isActiveRecoveryPreviewActive()) {
            handler.postDelayed(trialRefresh, 1000L)
        }
    }

    private fun renderState() {
        val subscribed = prefs.hasActiveSubscription
        val previewActive = prefs.isActiveRecoveryPreviewActive()
        val canPreview = prefs.canStartActiveRecoveryPreview()

        binding.pillPremiumBadge.visibility = if (subscribed) View.VISIBLE else View.GONE
        binding.txtPreviewNoCard.visibility = if (!subscribed && canPreview) View.VISIBLE else View.GONE

        when {
            subscribed -> {
                binding.btnStartPreview.isClickable = false
                binding.btnStartPreview.setCardBackgroundColor(ContextCompat.getColor(this, R.color.surface_tonal))
                binding.txtStartPreview.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                binding.txtStartPreview.setText(R.string.premium_trial_unlocked)
            }
            canPreview -> {
                binding.btnStartPreview.isClickable = true
                binding.btnStartPreview.setCardBackgroundColor(ContextCompat.getColor(this, R.color.accent))
                binding.txtStartPreview.setTextColor(ContextCompat.getColor(this, R.color.on_accent))
                binding.txtStartPreview.setText(R.string.active_recovery_try_free)
            }
            previewActive -> {
                binding.btnStartPreview.isClickable = false
                binding.btnStartPreview.setCardBackgroundColor(ContextCompat.getColor(this, R.color.surface_tonal))
                binding.txtStartPreview.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                binding.txtStartPreview.text = getString(
                    R.string.premium_trial_active,
                    formatPauseDuration(prefs.activeRecoveryPreviewRemainingSeconds()),
                )
            }
            else -> {
                binding.btnStartPreview.isClickable = false
                binding.btnStartPreview.setCardBackgroundColor(ContextCompat.getColor(this, R.color.surface_tonal))
                binding.txtStartPreview.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                binding.txtStartPreview.setText(R.string.premium_trial_expired)
            }
        }

        if (subscribed) {
            binding.btnSubscribe.setCardBackgroundColor(ContextCompat.getColor(this, R.color.surface_card))
            binding.txtSubscribeLabel.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            binding.txtSubscribeLabel.setText(R.string.premium_manage_subscription)
            binding.txtCancelAnytime.visibility = View.GONE
            binding.txtRestoreDot.visibility = View.GONE
            binding.btnRestorePurchase.visibility = View.GONE
        } else {
            binding.btnSubscribe.setCardBackgroundColor(ContextCompat.getColor(this, R.color.accent))
            binding.txtSubscribeLabel.setTextColor(ContextCompat.getColor(this, R.color.on_accent))
            val price = PremiumBilling.formattedMonthlyPrice
            binding.txtSubscribeLabel.text = if (!price.isNullOrBlank()) {
                getString(R.string.premium_subscribe_price, price)
            } else {
                getString(R.string.premium_subscribe_monthly)
            }
            binding.txtCancelAnytime.visibility = View.VISIBLE
            binding.txtRestoreDot.visibility = View.VISIBLE
            binding.btnRestorePurchase.visibility = View.VISIBLE
        }
    }

    private fun showToast(message: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
    }
}
