package com.amresh.cortex;

import android.content.Context;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

/**
 * Middle tab: the 7-day schedule (today + the next 6 days). It opens on today; slide left/right
 * or tap a day to jump. At the first and last day a swipe moves on to the neighbouring main tab.
 */
public class ScheduleFragment extends Fragment {

    private long todayStart;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_schedule, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        todayStart = ScheduleManager.startOfDay(System.currentTimeMillis());

        TabLayout tabs = view.findViewById(R.id.scheduleTabs);
        ViewPager2 pager = view.findViewById(R.id.schedulePager);
        pager.setAdapter(new FragmentStateAdapter(getChildFragmentManager(),
                getViewLifecycleOwner().getLifecycle()) {
            @NonNull
            @Override
            public Fragment createFragment(int position) {
                return ScheduleDayFragment.newInstance(ScheduleManager.addDays(todayStart, position));
            }

            @Override
            public int getItemCount() {
                return ScheduleManager.DAYS;
            }
        });

        new TabLayoutMediator(tabs, pager, (tab, position) -> {
            if (position == 0) {
                tab.setText(R.string.schedule_today);
            } else if (position == 1) {
                tab.setText(R.string.schedule_tomorrow);
            } else {
                tab.setText(DateFormat.format("EEE d", ScheduleManager.addDays(todayStart, position)));
            }
        }).attach();

        // Opens on today (position 0).
        pager.setCurrentItem(0, false);

        // Whenever the task list changes, pull the change into the schedule.
        final Context app = requireContext().getApplicationContext();
        AppDatabase.get(app).taskDao().observeActive().observe(getViewLifecycleOwner(),
                tasks -> AppDatabase.IO.execute(() -> ScheduleManager.sync(app)));
    }

    @Override
    public void onResume() {
        super.onResume();
        // If the app stayed open past midnight, rebuild so "today" is correct again.
        if (ScheduleManager.startOfDay(System.currentTimeMillis()) != todayStart) {
            requireActivity().recreate();
            return;
        }
        final Context app = requireContext().getApplicationContext();
        AppDatabase.IO.execute(() -> ScheduleManager.sync(app));
    }
}
