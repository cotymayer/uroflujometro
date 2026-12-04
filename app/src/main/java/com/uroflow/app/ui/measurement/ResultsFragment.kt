package com.uroflow.app.ui.measurement

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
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
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Study
import com.uroflow.app.data.model.User
import com.uroflow.app.databinding.FragmentResultsBinding
import com.uroflow.app.pdf.PdfExportHelper
import com.uroflow.app.repository.StudyRepository
import com.uroflow.app.utils.ChartUtils
import com.uroflow.app.utils.ChipUtils
import com.uroflow.app.utils.Formatters
import com.uroflow.app.utils.GalleryPermission
import com.uroflow.app.utils.IcsReference
import com.uroflow.app.viewmodel.AuthViewModel
import com.uroflow.app.viewmodel.HistoryViewModel
import com.uroflow.app.viewmodel.MeasurementViewModel
import kotlinx.coroutines.launch

class ResultsFragment : Fragment() {

    private var _binding: FragmentResultsBinding? = null
    private val binding get() = _binding!!

    private var detailExpanded = false

    /**
     * Guardar en la galería pública en Android 9 o anterior necesita WRITE_EXTERNAL_STORAGE
     * (ver [GalleryPermission]); este launcher tiene que registrarse en la construcción del
     * Fragment, no más tarde, por eso es una propiedad y no algo dentro de un método.
     */
    private val requestGalleryPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            exportImage { Toast.makeText(requireContext(), R.string.export_image_saved, Toast.LENGTH_SHORT).show() }
        } else {
            Toast.makeText(requireContext(), R.string.export_image_permission_denied, Toast.LENGTH_SHORT).show()
        }
    }

    private val measurementViewModel: MeasurementViewModel by activityViewModels {
        val db = AppDatabase.getInstance(requireActivity().application)
        MeasurementViewModel.provideFactory(
            StudyRepository(db.studyDao(), db.flowSampleDao(), db, db.rawMassSampleDao()),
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

        val (statusText, statusColor) = when (results.clasificacion) {
            Clasificacion.NORMAL -> getString(R.string.label_complete) to R.color.color_accent
            Clasificacion.BAJO -> getString(R.string.label_review) to R.color.color_warning
            Clasificacion.NO_EVALUABLE -> getString(R.string.label_no_evaluable) to R.color.color_text_muted
        }
        ChipUtils.styleChip(binding.chipStatus, statusText, statusColor)

        binding.statQmax.textResultLabel.text = getString(R.string.label_qmax)
        binding.statQmax.textResultValue.text = Formatters.formatMlSRounded(results.qmax)
        ChipUtils.styleClasificacionChip(binding.statQmax.chipResultStatus, results.clasificacion)

        binding.statQavg.textResultLabel.text = getString(R.string.label_qavg)
        binding.statQavg.textResultValue.text = Formatters.formatMlS(results.qavg)
        ChipUtils.styleClasificacionChip(binding.statQavg.chipResultStatus, results.clasificacion)

        binding.statTvoid.textResultLabel.text = getString(R.string.label_tvoid)
        binding.statTvoid.textResultValue.text = Formatters.formatSeconds(results.tvoid)
        ChipUtils.styleClasificacionChip(binding.statTvoid.chipResultStatus, results.clasificacion)

        binding.statVolumeTotal.textResultLabel.text = getString(R.string.label_volume_total)
        binding.statVolumeTotal.textResultValue.text = Formatters.formatMlRounded10(results.volumenTotal)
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
        binding.textVoidLine.text = Formatters.formatVoidLine(results.qmax, results.volumenTotal)

        val invalidReason = measurementViewModel.invalidReason.value
        binding.textInvalidBanner.visibility = if (invalidReason != null) View.VISIBLE else View.GONE
        if (invalidReason != null) {
            binding.textInvalidBanner.text = getString(R.string.label_study_invalid_banner, invalidReason)
        }

        ChartUtils.renderFlowChart(
            chart = binding.chartFlowResults,
            samples = measurementViewModel.liveSamples.value,
            qmax = results.qmax,
            tQmaxSeconds = results.tqmax,
            voidingStartMs = measurementViewModel.voidingStartMs.value,
            voidingEndMs = measurementViewModel.voidingEndMs.value
        )
        ChartUtils.renderVolumeChart(binding.chartVolumeResults, measurementViewModel.liveSamples.value)
    }

    private fun showExportSheet() {
        val dialog = BottomSheetDialog(requireContext())
        val sheetView = layoutInflater.inflate(R.layout.bottomsheet_export, null)
        dialog.setContentView(sheetView)

        sheetView.findViewById<View>(R.id.optionDownloadPdf).setOnClickListener {
            dialog.dismiss()
            exportPdf { Toast.makeText(requireContext(), R.string.export_pdf_saved, Toast.LENGTH_SHORT).show() }
        }
        sheetView.findViewById<View>(R.id.optionSaveImage).setOnClickListener {
            dialog.dismiss()
            saveImageWithPermissionCheck()
        }
        sheetView.findViewById<View>(R.id.optionSendEmail).setOnClickListener {
            dialog.dismiss()
            exportPdf { uri -> shareViaEmail(uri) }
        }
        sheetView.findViewById<View>(R.id.optionExportCsv).setOnClickListener {
            dialog.dismiss()
            exportCsv { Toast.makeText(requireContext(), R.string.export_csv_saved, Toast.LENGTH_SHORT).show() }
        }

        dialog.show()
    }

    private fun exportPdf(onSuccess: (Uri) -> Unit) {
        exportReport(generator = PdfExportHelper::generate, onSuccess = onSuccess)
    }

    /** Igual que [exportPdf], pero guarda una imagen PNG en la galería en vez de un PDF. */
    private fun exportImage(onSuccess: (Uri) -> Unit) {
        exportReport(generator = PdfExportHelper::generateImage, onSuccess = onSuccess)
    }

    /** En Android 10+ no hace falta nada; en 9 o anterior, pide WRITE_EXTERNAL_STORAGE primero. */
    private fun saveImageWithPermissionCheck() {
        if (GalleryPermission.isGranted(requireContext())) {
            exportImage { Toast.makeText(requireContext(), R.string.export_image_saved, Toast.LENGTH_SHORT).show() }
        } else {
            requestGalleryPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    private fun exportReport(
        generator: suspend (Context, User, Study, List<FlowSample>, Long?, Long?) -> Uri?,
        onSuccess: (Uri) -> Unit
    ) {
        val study = historyViewModel.studies.value.firstOrNull()
        val user = authViewModel.currentUser.value
        if (study == null || user == null) {
            Toast.makeText(requireContext(), R.string.export_error, Toast.LENGTH_SHORT).show()
            return
        }
        val samples = measurementViewModel.liveSamples.value
        val voidingStartMs = measurementViewModel.voidingStartMs.value
        val voidingEndMs = measurementViewModel.voidingEndMs.value

        viewLifecycleOwner.lifecycleScope.launch {
            val uri = generator(requireContext(), user, study, samples, voidingStartMs, voidingEndMs)
            if (uri != null) {
                onSuccess(uri)
            } else {
                Toast.makeText(requireContext(), R.string.export_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun exportCsv(onSuccess: (Uri) -> Unit) {
        val study = historyViewModel.studies.value.firstOrNull()
        val user = authViewModel.currentUser.value
        if (study == null || user == null) {
            Toast.makeText(requireContext(), R.string.export_error, Toast.LENGTH_SHORT).show()
            return
        }
        val samples = measurementViewModel.liveSamples.value
        viewLifecycleOwner.lifecycleScope.launch {
            val uri = PdfExportHelper.generateCsv(requireContext(), user, study, samples)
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
