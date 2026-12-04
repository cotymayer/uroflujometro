package com.uroflow.app.ui.history

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.uroflow.app.R
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.data.model.Study
import com.uroflow.app.data.model.User
import com.uroflow.app.databinding.FragmentStudyDetailBinding
import com.uroflow.app.pdf.PdfExportHelper
import com.uroflow.app.utils.ChartUtils
import com.uroflow.app.utils.ChipUtils
import com.uroflow.app.utils.Formatters
import com.uroflow.app.utils.GalleryPermission
import com.uroflow.app.utils.IcsReference
import com.uroflow.app.viewmodel.AuthViewModel
import com.uroflow.app.viewmodel.HistoryViewModel
import kotlinx.coroutines.launch

class StudyDetailFragment : Fragment() {

    private var _binding: FragmentStudyDetailBinding? = null
    private val binding get() = _binding!!

    private val historyViewModel: HistoryViewModel by activityViewModels {
        HistoryViewModel.provideFactory(requireActivity().application)
    }

    private val authViewModel: AuthViewModel by activityViewModels {
        AuthViewModel.provideFactory(requireActivity().application)
    }

    private var hasSelectedStudy = false

    /** Ver el comentario equivalente en ResultsFragment: el launcher se registra acá, no en un método. */
    private val requestGalleryPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            exportImage { Toast.makeText(requireContext(), R.string.export_image_saved, Toast.LENGTH_SHORT).show() }
        } else {
            Toast.makeText(requireContext(), R.string.export_image_permission_denied, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentStudyDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.buttonBack.setOnClickListener { findNavController().popBackStack() }
        binding.buttonMenu.setOnClickListener { showMenu(it) }
        binding.buttonDownloadPdf.setOnClickListener {
            exportPdf { Toast.makeText(requireContext(), R.string.export_pdf_saved, Toast.LENGTH_SHORT).show() }
        }
        binding.buttonSaveImage.setOnClickListener {
            saveImageWithPermissionCheck()
        }
        binding.buttonSendEmail.setOnClickListener {
            exportPdf { uri -> shareViaEmail(uri) }
        }
        binding.buttonExportCsv.setOnClickListener {
            exportCsv { Toast.makeText(requireContext(), R.string.export_csv_saved, Toast.LENGTH_SHORT).show() }
        }

        selectStudyFromArgs()
        observeSelection()
    }

    private fun selectStudyFromArgs() {
        val studyId = arguments?.getLong(ARG_STUDY_ID) ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                historyViewModel.studies.collect { studies ->
                    if (!hasSelectedStudy) {
                        val study = studies.firstOrNull { it.id == studyId }
                        if (study != null) {
                            hasSelectedStudy = true
                            historyViewModel.selectStudy(study)
                        }
                    }
                }
            }
        }
    }

    private fun observeSelection() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    historyViewModel.selectedStudy.collect { study -> if (study != null) populateStudy(study) }
                }
                launch {
                    historyViewModel.selectedStudySamples.collect { samples ->
                        val study = historyViewModel.selectedStudy.value
                        ChartUtils.renderFlowChart(
                            chart = binding.chartFlowDetail,
                            samples = samples,
                            qmax = study?.qmax,
                            tQmaxSeconds = study?.tqmax
                        )
                        ChartUtils.renderVolumeChart(binding.chartVolumeDetail, samples)
                    }
                }
            }
        }
    }

    private fun populateStudy(study: Study) {
        binding.textStudyDetailTitle.text = getString(
            R.string.study_detail_title_format,
            Formatters.formatDateLong(study.fechaHora)
        )

        binding.textInvalidBannerDetail.visibility = if (study.notas != null) View.VISIBLE else View.GONE
        if (study.notas != null) {
            binding.textInvalidBannerDetail.text = getString(R.string.label_study_invalid_banner, study.notas)
        }

        binding.statQmax.textResultLabel.text = getString(R.string.label_qmax)
        binding.statQmax.textResultValue.text = Formatters.formatMlSRounded(study.qmax)
        ChipUtils.styleClasificacionChip(binding.statQmax.chipResultStatus, study.clasificacion)

        binding.statQavg.textResultLabel.text = getString(R.string.label_qavg)
        binding.statQavg.textResultValue.text = Formatters.formatMlS(study.qavg)
        ChipUtils.styleClasificacionChip(binding.statQavg.chipResultStatus, study.clasificacion)

        binding.statTvoid.textResultLabel.text = getString(R.string.label_tvoid)
        binding.statTvoid.textResultValue.text = Formatters.formatSeconds(study.tvoid)
        ChipUtils.styleClasificacionChip(binding.statTvoid.chipResultStatus, study.clasificacion)

        binding.statTqmax.textResultLabel.text = getString(R.string.label_tqmax)
        binding.statTqmax.textResultValue.text = Formatters.formatSeconds(study.tqmax)
        ChipUtils.styleClasificacionChip(binding.statTqmax.chipResultStatus, study.clasificacion)

        binding.statVolumeTotal.textResultLabel.text = getString(R.string.label_volume_total)
        binding.statVolumeTotal.textResultValue.text = Formatters.formatMlRounded10(study.volumenTotal)
        ChipUtils.styleClasificacionChip(binding.statVolumeTotal.chipResultStatus, study.clasificacion)

        binding.statQr.textResultLabel.text = getString(R.string.label_qr)
        binding.statQr.textResultValue.text = "%.2f".format(study.qr)
        ChipUtils.styleClasificacionChip(binding.statQr.chipResultStatus, study.clasificacion)

        val user = authViewModel.currentUser.value
        if (user != null) {
            val sexoTexto = if (user.sexo == Sexo.FEMENINO) {
                getString(R.string.radio_femenino)
            } else {
                getString(R.string.radio_masculino)
            }
            val edad = Formatters.calculateAge(user.fechaNacimiento)
            binding.textIcsReferenceDetail.text = getString(
                R.string.ics_reference_detail_format,
                sexoTexto,
                edad,
                IcsReference.getQmaxReference(user.sexo)
            )
        }
        binding.textVoidLineDetail.text = Formatters.formatVoidLine(study.qmax, study.volumenTotal)

        ChartUtils.renderFlowChart(
            chart = binding.chartFlowDetail,
            samples = historyViewModel.selectedStudySamples.value,
            qmax = study.qmax,
            tQmaxSeconds = study.tqmax
        )
        ChartUtils.renderVolumeChart(binding.chartVolumeDetail, historyViewModel.selectedStudySamples.value)
    }

    private fun showMenu(anchor: View) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.menu.add(getString(R.string.menu_delete_study))
        popup.setOnMenuItemClickListener {
            confirmDelete()
            true
        }
        popup.show()
    }

    private fun confirmDelete() {
        val study = historyViewModel.selectedStudy.value ?: return
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.dialog_delete_study_title)
            .setMessage(R.string.dialog_delete_study_message)
            .setPositiveButton(R.string.btn_delete) { _, _ ->
                historyViewModel.deleteStudy(study)
                findNavController().popBackStack()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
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
        val study = historyViewModel.selectedStudy.value
        val user = authViewModel.currentUser.value
        if (study == null || user == null) {
            Toast.makeText(requireContext(), R.string.export_error, Toast.LENGTH_SHORT).show()
            return
        }
        // Un estudio del historial no tiene guardado el instante de INICIO/FIN de micción
        // (solo se conoce en vivo, ver MeasurementViewModel): el gráfico se dibuja igual, sin
        // esas líneas de referencia, como ya pasaba con el gráfico interactivo de esta pantalla.
        val samples = historyViewModel.selectedStudySamples.value

        viewLifecycleOwner.lifecycleScope.launch {
            val uri = generator(requireContext(), user, study, samples, null, null)
            if (uri != null) {
                onSuccess(uri)
            } else {
                Toast.makeText(requireContext(), R.string.export_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun exportCsv(onSuccess: (Uri) -> Unit) {
        val study = historyViewModel.selectedStudy.value
        val user = authViewModel.currentUser.value
        if (study == null || user == null) {
            Toast.makeText(requireContext(), R.string.export_error, Toast.LENGTH_SHORT).show()
            return
        }
        val samples = historyViewModel.selectedStudySamples.value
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
        _binding = null
    }

    companion object {
        private const val ARG_STUDY_ID = "studyId"
    }
}
