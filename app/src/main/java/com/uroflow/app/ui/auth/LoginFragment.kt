package com.uroflow.app.ui.auth

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.uroflow.app.R
import com.uroflow.app.data.model.User
import com.uroflow.app.databinding.FragmentLoginBinding
import com.uroflow.app.viewmodel.AuthViewModel
import kotlinx.coroutines.launch

/**
 * Punto de entrada de la app: como el dispositivo es compartido entre pacientes, acá se
 * elige quién lo está usando ahora (perfil existente) o se crea uno nuevo.
 */
class LoginFragment : Fragment() {

    private var _binding: FragmentLoginBinding? = null
    private val binding get() = _binding!!

    private lateinit var adapter: UserAdapter

    private val authViewModel: AuthViewModel by activityViewModels {
        AuthViewModel.provideFactory(requireActivity().application)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLoginBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = UserAdapter { user -> onUserSelected(user) }
        binding.recyclerUsers.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerUsers.adapter = adapter

        binding.buttonNewPatient.setOnClickListener {
            findNavController().navigate(R.id.action_loginFragment_to_registerFragment)
        }

        observeUsers()
    }

    private fun onUserSelected(user: User) {
        authViewModel.login(user)
        findNavController().navigate(R.id.action_loginFragment_to_homeFragment)
    }

    private fun observeUsers() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                authViewModel.allUsers.collect { users ->
                    adapter.submitList(users)
                    binding.textEmptyUsers.visibility = if (users.isEmpty()) View.VISIBLE else View.GONE
                    binding.recyclerUsers.visibility = if (users.isEmpty()) View.GONE else View.VISIBLE
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
