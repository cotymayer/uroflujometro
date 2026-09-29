package com.uroflow.app.ui.measurement

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.fragment.findNavController
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.uroflow.app.R
import com.uroflow.app.ble.BleManager
import com.uroflow.app.data.local.AppDatabase
import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.databinding.FragmentResultsBinding
import com.uroflow.app.pdf.PdfExportHelper
import com.uroflow.app.repository.StudyRepository
import com.uroflow.app.utils.ChartUtils
import com.uroflow.app.utils.ChipUtils
import com.uroflow.app.utils.Formatters
import com.uroflow.app.utils.IcsReference
import com.uroflow.app.viewmodel.AuthViewModel
import com.uroflow.app.viewmodel.HistoryViewModel
import com.uroflow.app.viewmodel.MeasurementViewModel
import kotlinx.coroutines.launch

class ResultsFragment : Fragment() {

    private var _binding: FragmentResultsBinding? = null
    private val binding get() = _binding!!

    private var detailExpanded = false

    private val measurementViewModel: MeasurementViewModel by activityViewModels {
        val db = AppDatabase.getInstance(requireActivity().application)
        MeasurementViewModel.provideFactory(
            StudyRepository(db.studyDao(), db.flowSampleDao(), db),
            BleManager.getInstance(requireContext())
        )
    }

    private val authViewModel: AuthViewModel by activityViewModels {
        AuthViewModel.provideFactory(requireActivity().application)
    }

    private val historyViewModel: HistoryViewModel by activityViewModels {
        HistoryViewModel.provideFactory(requireActivity().application)
    }

    /** Se agrega en onViewCreated y se saca en onDestroyView para no filtrarlo en el NavController. */
    private val destinationChangedListener = NavController.OnDestinationChangedListener { _, destination, _ ->
        if (destination.id != R.id.resultsFragment) {
            measurementViewModel.reset()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentResultsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        findNavController().addOnDestinationChangedListener(destinationChangedListener)

        binding.buttonToggleDetail.setOnClickListener { toggleDetail() }
        binding.buttonExport.setOnClickListener { showExportSheet() }

        populateResults()
    }

    private fun toggleDetail() {
        detailExpanded = !detailExpanded
        binding.groupFullDetail.visibility = if (detailExpanded) View.VISIBLE else View.GONE
        binding.buttonToggleDetail.text = getString(
            if (detailExpanded) R.string.btn_hide_full_detail else R.string.btn_show_full_detail
        )
    }

    private fun populateResults() {
        val results = measurementViewModel.results.value ?: return
        val sexo = authViewModel.currentUser.value?.sexo

        val (statusText, statusColor) = if (results.clasificacion == Clasificacion.NORMAL) {
            getString(R.string.label_complete) to R.color.color_accent
        } else {
            getString(R.string.label_review) to R.color.color_warning
        }
        ChipUtils.styleChip(binding.chipStatus, statusText, statusColor)

        binding.statQmax.textResultLabel.text = getString(R.string.label_qmax)
        binding.statQmax.textResultValue.text = Formatters.formatMlS(results.qmax)
        ChipUtils.styleClasificacionChip(binding.statQmax.chipResultStatus, results.clasificacion)

        binding.statQavg.textResultLabel.text = getString(R.string.label_qavg)
        binding.statQavg.textResultValue.text = Formatters.formatMlS(results.qavg)
        ChipUtils.styleClasificacionChip(binding.statQavg.chipResultStatus, results.clasificacion)

        binding.statTvoid.textResultLabel.text = getString(R.string.label_tvoid)
        binding.statTvoid.textResultValue.text = Formatters.formatSeconds(results.tvoid)
        ChipUtils.styleClasificacionChip(binding.statTvoid.chipResultStatus, results.clasificacion)

        binding.statVolumeTotal.textResultLabel.text = getString(R.string.label_volume_total)
        binding.statVolumeTotal.textResultValue.text = Formatters.formatMl(results.volumenTotal)
        ChipUtils.styleClasificacionChip(binding.statVolumeTotal.chipResultStatus, results.clasificacion)

        binding.textTqmax.text = getString(R.string.label_tqmax_value, Formatters.formatSeconds(results.tqmax))
        binding.textTiempoFlujo.text =
            getString(R.string.label_tiempo_flujo_value, Formatters.formatSeconds(results.tFlujo))
        binding.textQr.text = getString(R.string.label_qr_value, "%.2f".format(results.qr))
        if (sexo != null) {
            binding.textIcsReference.text = getString(
                R.string.label_ics_reference_value,
                IcsReference.getQmaxReference(sexo)
            )
        }

        val invalidReason = measurementViewModel.invalidReason.value
        binding.textInvalidBanner.visibility = if (invalidReason != null) View.VISIBLE else View.GONE
        if (invalidReason != null) {
            binding.textInvalidBanner.text = getString(R.string.label_study_invalid_banner, invalidReason)
        }

        ChartUtils.renderFlowChart(
            chart = binding.chartFlowResults,
            samples = measurementViewModel.liveSamples.value,
            tQmaxSeconds = results.tqmax,
            voidingStartMs = measurementViewModel.voidingStartMs.value,
            voidingEndMs = measurementViewModel.voidingEndMs.value
        )
    }

    private fun showExportSheet() {
        val dialog = BottomSheetDialog(requireContext())
        val sheetView = layoutInflater.inflate(R.layout.bottomsheet_export, null)
        dialog.setContentView(sheetView)

        sheetView.findViewById<View>(R.id.optionDownloadPdf).setOnClickListener {
            dialog.dismiss()
            exportPdf { Toast.makeText(requireContext(), R.string.export_pdf_saved, Toast.LENGTH_SHORT).show() }
        }
        sheetView.findViewById<View>(R.id.optionSendEmail).setOnClickListener {
            dialog.dismiss()
            exportPdf { uri -> shareViaEmail(uri) }
        }

        dialog.show()
    }

    private fun exportPdf(onSuccess: (Uri) -> Unit) {
        val study = historyViewModel.studies.value.firstOrNull()
        val user = authViewModel.currentUser.value
        if (study == null || user == null) {
            Toast.makeText(requireContext(), R.string.export_error, Toast.LENGTH_SHORT).show()
            return
        }
        val bitmap = binding.chartFlowResults.chartBitmap

        viewLifecycleOwner.lifecycleScope.launch {
            val uri = PdfExportHelper.generate(requireContext(), user, study, bitmap)
            if (uri != null) {
                onSuccess(uri)
            } else {
                Toast.makeText(requireContext(), R.string.export_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun shareViaEmail(uri: Uri) {
        val intent = PdfExportHelper.buildEmailIntent(
            requireContext(),
            uri,
            authViewModel.currentUser.value?.emailProfesional
        )
        startActivity(Intent.createChooser(intent, getString(R.string.export_send_email)))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        findNavController().removeOnDestinationChangedListener(destinationChangedListener)
        _binding = null
    }
}
