package com.opensource.desocial.ui.main

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.opensource.desocial.databinding.SheetSmartTimerBinding
import com.opensource.desocial.ui.settings.SettingsActivity

class SmartTimerSheet : BottomSheetDialogFragment() {

    private var _binding: SheetSmartTimerBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetSmartTimerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.btnSettings.setOnClickListener {
            val context = requireContext()
            dismiss()
            context.startActivity(Intent(context, SettingsActivity::class.java))
        }
        binding.btnGotIt.setOnClickListener {
            dismiss()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
