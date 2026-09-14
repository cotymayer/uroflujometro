package com.uroflow.app.ui.history

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.uroflow.app.R
import com.uroflow.app.data.model.Study
import com.uroflow.app.databinding.FragmentHistoryBinding
import com.uroflow.app.utils.ChartUtils
import com.uroflow.app.viewmodel.HistoryViewModel
import kotlinx.coroutines.launch
import kotlin.math.abs

class HistoryFragment : Fragment() {

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!

    private lateinit var adapter: StudyAdapter

    private val historyViewModel: HistoryViewModel by activityViewModels {
        HistoryViewModel.provideFactory(requireActivity().application)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = StudyAdapter { study -> goToStudyDetail(study) }
        binding.recyclerStudies.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerStudies.adapter = adapter

        binding.buttonBack.setOnClickListener { findNavController().popBackStack() }

        binding.toggleView.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) updateViewMode(showList = checkedId == R.id.buttonToggleList)
        }

        observeStudies()
    }

    private fun goToStudyDetail(study: Study) {
        findNavController().navigate(
            R.id.action_historyFragment_to_studyDetailFragment,
            bundleOf("studyId" to study.id)
        )
    }

    private fun observeStudies() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                historyViewModel.studies.collect { studies -> updateStudies(studies) }
            }
        }
    }

    private fun updateStudies(studies: List<Study>) {
        binding.textStudyCount.text = getString(R.string.study_count_format, studies.size)
        adapter.submitList(studies)

        binding.groupEmptyState.visibility = if (studies.isEmpty()) View.VISIBLE else View.GONE

        if (studies.isNotEmpty()) {
            updateEvolution(studies)
        }

        val showList = binding.toggleView.checkedButtonId == R.id.buttonToggleList
        updateViewMode(showList)
    }

    private fun updateViewMode(showList: Boolean) {
        val hasStudies = historyViewModel.studies.value.isNotEmpty()
        binding.recyclerStudies.visibility = if (hasStudies && showList) View.VISIBLE else View.GONE
        binding.groupEvolution.visibility = if (hasStudies && !showList) View.VISIBLE else View.GONE
    }

    private fun updateEvolution(studies: List<Study>) {
        val sorted = studies.sortedBy { it.fechaHora }
        val first = sorted.first().qmax
        val last = sorted.last().qmax
        val delta = last - first

        binding.textEvolutionSummary.text = getString(
            R.string.evolution_summary_format,
            "%.1f".format(first),
            "%.1f".format(last)
        )
        binding.textEvolutionDelta.text = getString(
            if (delta >= 0) R.string.evolution_delta_positive_format else R.string.evolution_delta_negative_format,
            "%.1f".format(abs(delta))
        )
        binding.textEvolutionDelta.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (delta >= 0) R.color.color_accent else R.color.color_warning
            )
        )

        ChartUtils.renderEvolutionChart(binding.chartEvolution, studies)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
