package com.uroflow.app.ui.auth

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.uroflow.app.R
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.data.model.User
import com.uroflow.app.databinding.FragmentRegisterBinding
import com.uroflow.app.viewmodel.AuthViewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class RegisterFragment : Fragment() {

    private var _binding: FragmentRegisterBinding? = null
    private val binding get() = _binding!!

    private val authViewModel: AuthViewModel by activityViewModels {
        AuthViewModel.provideFactory(requireActivity().application)
    }

    private var fechaNacimientoMillis: Long? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentRegisterBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.toolbar.setNavigationOnClickListener { findNavController().popBackStack() }

        binding.inputFechaNacimiento.setOnClickListener { showDatePicker() }
        binding.fieldFechaNacimiento.setEndIconOnClickListener { showDatePicker() }

        binding.buttonSave.setOnClickListener { onSaveClicked() }
    }

    private fun showDatePicker() {
        val calendar = Calendar.getInstance()
        DatePickerDialog(
            requireContext(),
            { _, year, month, dayOfMonth ->
                calendar.set(year, month, dayOfMonth, 0, 0, 0)
                calendar.set(Calendar.MILLISECOND, 0)
                fechaNacimientoMillis = calendar.timeInMillis
                binding.inputFechaNacimiento.setText(
                    SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(calendar.time)
                )
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun onSaveClicked() {
        val nombre = binding.inputNombre.text?.toString()?.trim().orEmpty()
        val apellido = binding.inputApellido.text?.toString()?.trim().orEmpty()
        val sexo = when (binding.radioGroupSexo.checkedRadioButtonId) {
            R.id.radioFemenino -> Sexo.FEMENINO
            R.id.radioMasculino -> Sexo.MASCULINO
            else -> null
        }

        val camposCompletos = nombre.isNotEmpty() &&
            apellido.isNotEmpty() &&
            fechaNacimientoMillis != null &&
            sexo != null

        if (!camposCompletos) {
            Toast.makeText(
                requireContext(),
                getString(R.string.register_missing_fields),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val user = User(
            id = 0,
            nombre = nombre,
            apellido = apellido,
            fechaNacimiento = fechaNacimientoMillis!!,
            sexo = sexo!!,
            emailProfesional = null,
            nombreProfesional = null
        )

        viewLifecycleOwner.lifecycleScope.launch {
            authViewModel.registerAndLogin(user)
            findNavController().navigate(R.id.action_registerFragment_to_homeFragment)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
