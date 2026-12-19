package com.example.packmateapp.ui.packing

import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.example.packmateapp.R
import com.example.packmateapp.data.PackRepository
import com.example.packmateapp.data.entity.PackingItemEntity
import com.example.packmateapp.data.entity.TripEntity
import com.example.packmateapp.databinding.DialogItemEditBinding
import com.example.packmateapp.databinding.FragmentPackingListBinding
import com.example.packmateapp.model.ItemCategory
import com.example.packmateapp.util.DateUtils
import com.example.packmateapp.util.NavKeys
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PackingListFragment : Fragment(R.layout.fragment_packing_list) {

    private var _binding: FragmentPackingListBinding? = null
    private val binding get() = _binding!!

    private lateinit var repository: PackRepository
    private lateinit var adapter: PackingAdapter

    private var tripId = -1L

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentPackingListBinding.bind(view)
        repository = PackRepository.getInstance(requireContext())
        tripId = arguments?.getLong(NavKeys.TRIP_ID, -1L) ?: -1L

        binding.header.btnBack.setOnClickListener { findNavController().popBackStack() }

        adapter = PackingAdapter(
            onCheckedChange = { item, isPacked -> onItemChecked(item, isPacked) },
            onItemNameClick = { item -> showEditItemDialog(item) },
            onItemLongClick = { item -> deleteItem(item) }
        )
        binding.recyclerPacking.adapter = adapter

        binding.btnAddItem.setOnClickListener {
            // 빠르게 두 번 누르면 이미 짐 추가 화면이라 action을 찾지 못해 앱이 죽으므로 확인 후 이동
            if (findNavController().currentDestination?.id != R.id.packingListFragment) return@setOnClickListener
            val bundle = Bundle().apply { putLong(NavKeys.TRIP_ID, tripId) }
            findNavController().navigate(R.id.action_packingListFragment_to_itemAddFragment, bundle)
        }

        binding.btnLoadDefault.setOnClickListener {
            // 불러오는 동안 다시 누르면 같은 기본 짐이 두 번 들어가므로 버튼을 잠시 막는다
            binding.btnLoadDefault.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                val added = try {
                    repository.loadDefaultItems(tripId)
                } finally {
                    _binding?.btnLoadDefault?.isEnabled = true
                }
                val message = if (added > 0) {
                    getString(R.string.toast_default_loaded, added)
                } else {
                    getString(R.string.toast_default_none)
                }
                Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
                refreshItems()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val trip = repository.getTrip(tripId)
            if (trip == null) {
                findNavController().popBackStack()
                return@launch
            }
            showTripInfo(trip)
            // 이미 다 챙긴 상태로 들어와도 완료 화면으로 자동 이동하지 않는다
            refreshItems()
        }
    }

    private fun showTripInfo(trip: TripEntity) {
        binding.header.tvHeaderTitle.text = trip.name
        val dDay = DateUtils.dDayText(requireContext(), trip.startDate)
        val text = getString(
            R.string.trip_schedule_format,
            DateUtils.toMonthDay(trip.startDate),
            trip.days,
            dDay
        )
        // D-day 부분만 굵게
        val spannable = SpannableString(text)
        val start = text.lastIndexOf(dDay)
        if (dDay.isNotEmpty() && start >= 0) {
            spannable.setSpan(
                StyleSpan(Typeface.BOLD),
                start,
                start + dDay.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        binding.tvTripInfo.text = spannable
    }

    // 목록과 진행률을 DB에서 다시 읽는다. 전체 1개 이상이고 모두 챙겼으면 true
    private suspend fun refreshItems(): Boolean {
        val items = repository.getItems(tripId)
        val total = repository.countAll(tripId)
        val packed = repository.countPacked(tripId)

        adapter.submitList(items)
        binding.bearPack.submit(
            packed = items.filter { it.isPacked }
                .map { BearPackView.PileItem(it.itemId, ItemCategory.fromName(it.category).emoji) },
            totalCount = total
        )
        binding.tvEmpty.isVisible = items.isEmpty()

        val percent = if (total > 0) packed * 100 / total else 0
        binding.progressPacked.max = total.coerceAtLeast(1)
        binding.progressPacked.progress = packed
        binding.tvProgress.text = getString(R.string.progress_format, packed, total, percent)

        return total > 0 && packed == total
    }

    private fun onItemChecked(item: PackingItemEntity, isPacked: Boolean) {
        viewLifecycleOwner.lifecycleScope.launch {
            repository.setPacked(item.itemId, isPacked)
            val allPacked = refreshItems()
            // 마지막 짐을 체크해서 전부 챙겨졌을 때만 완료 화면으로 이동
            if (!isPacked || !allPacked) return@launch
            // 곰돌이가 마지막 짐을 쌓고 만세하는 모습을 잠깐 보여 준 뒤 이동
            delay(COMPLETE_DELAY_MS)
            // 기다리는 동안 체크를 풀었을 수 있으니 다시 확인
            val stillAllPacked = repository.countPacked(tripId) == repository.countAll(tripId)
            if (stillAllPacked &&
                findNavController().currentDestination?.id == R.id.packingListFragment
            ) {
                val bundle = Bundle().apply { putLong(NavKeys.TRIP_ID, tripId) }
                findNavController().navigate(R.id.action_packingListFragment_to_packCompleteFragment, bundle)
            }
        }
    }

    // 짐 이름을 눌렀을 때: 이름·카테고리·수량을 고치는 대화상자
    private fun showEditItemDialog(item: PackingItemEntity) {
        val dialogBinding = DialogItemEditBinding.inflate(layoutInflater)
        val categories = ItemCategory.entries
        var quantity = item.quantity.coerceAtLeast(1)

        val spinnerAdapter = ArrayAdapter(requireContext(), R.layout.item_spinner, categories.map { it.label })
        spinnerAdapter.setDropDownViewResource(R.layout.item_spinner)
        dialogBinding.spinnerCategory.adapter = spinnerAdapter
        dialogBinding.spinnerCategory.setSelection(categories.indexOf(ItemCategory.fromName(item.category)))

        dialogBinding.etItemName.setText(item.name)
        dialogBinding.etItemName.setSelection(item.name.length)
        dialogBinding.tvQuantity.text = quantity.toString()
        dialogBinding.btnMinus.setOnClickListener {
            if (quantity > 1) {
                quantity--
                dialogBinding.tvQuantity.text = quantity.toString()
            }
        }
        dialogBinding.btnPlus.setOnClickListener {
            quantity++
            dialogBinding.tvQuantity.text = quantity.toString()
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_edit_item_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_save, null)
            .show()

        // 이름이 비어 있으면 닫지 않도록 저장 버튼 동작을 직접 지정
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = dialogBinding.etItemName.text.toString().trim()
            if (name.isEmpty()) {
                dialogBinding.etItemName.error = getString(R.string.error_item_name_empty)
                dialogBinding.etItemName.requestFocus()
                return@setOnClickListener
            }
            // 체크 상태(isPacked)와 tripId는 그대로 두고 수정한 값만 바꾼다
            val updated = item.copy(
                name = name,
                category = categories[dialogBinding.spinnerCategory.selectedItemPosition].name,
                quantity = quantity
            )
            dialog.dismiss()
            viewLifecycleOwner.lifecycleScope.launch {
                repository.updateItem(updated)
                Toast.makeText(
                    requireContext(),
                    getString(R.string.toast_item_updated, updated.name),
                    Toast.LENGTH_SHORT
                ).show()
                refreshItems()
            }
        }
    }

    private fun deleteItem(item: PackingItemEntity) {
        viewLifecycleOwner.lifecycleScope.launch {
            repository.deleteItem(item)
            Toast.makeText(
                requireContext(),
                getString(R.string.toast_item_deleted, item.name),
                Toast.LENGTH_SHORT
            ).show()
            refreshItems()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val COMPLETE_DELAY_MS = 1200L
    }
}
