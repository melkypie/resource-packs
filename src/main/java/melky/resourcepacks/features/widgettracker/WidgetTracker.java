/*
 * Copyright (c) 2025, Ron Young <https://github.com/raiyni>
 * Copyright (c) 2026, Alex Bristow <https://github.com/abristow3>
 * All rights reserved.
 *
 *  Redistribution and use in source and binary forms, with or without
 *  modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 *     list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *     this list of conditions and the following disclaimer in the documentation
 *     and/or other materials provided with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND
 * ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package melky.resourcepacks.features.widgettracker;

import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Table;
import java.util.HashSet;
import java.util.Set;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import melky.resourcepacks.ResourcePacksConfig;
import melky.resourcepacks.features.overrides.WidgetPropertiesOverride;
import melky.resourcepacks.features.widgettracker.event.ScriptIgnored;
import melky.resourcepacks.features.widgettracker.event.WidgetChanged;
import melky.resourcepacks.features.widgettracker.event.WidgetTracked;
import melky.resourcepacks.features.widgettracker.event.WidgetUntracked;
import melky.resourcepacks.module.PluginLifecycleComponent;
import net.runelite.api.Client;
import net.runelite.api.events.PostClientTick;
import net.runelite.api.events.ScriptPostFired;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetType;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;

@Slf4j
@Singleton
public class WidgetTracker implements PluginLifecycleComponent
{
	@Inject
	private WidgetSelector widgetSelector;

	@Inject
	private Client client;

	@Inject
	private EventBus eventBus;

	@Inject
	private WidgetPropertiesOverride widgetPropertiesOverride;

	@Getter
	private final Table<Integer, Integer, WidgetState> trackedWidgets = HashBasedTable.create();

	private final Set<Integer> blacklist = new HashSet<>(Set.of(
		2512,
		3174,
		1004,
		3350,
		5935,
		5939,
		2100,
		4730,
		4671,
		1972,
		6388,
		98
	));

	// used to track the script call chain data
	private final Deque<Integer> scriptStack = new ArrayDeque<>();

	// for auto tracking widgets
	private final Table<Integer, Integer, Boolean> dismissedWidgets = HashBasedTable.create();
	private int ticksSince = 0;

	@Override
	public boolean isEnabled(ResourcePacksConfig config)
	{
		return widgetSelector.isEnabled(config);
	}

	@Subscribe
	public void onWidgetTracked(WidgetTracked event)
	{
		var w = event.getWidget();
		if (trackedWidgets.contains(w.getId(), w.getIndex()))
		{
			return;
		}

		trackedWidgets.put(w.getId(), w.getIndex(), w);

		log.debug("Tracking {}", event.getWidget().getName());
		log.debug("{}", trackedWidgets.values());
	}

	@Subscribe
	public void onWidgetUntracked(WidgetUntracked event)
	{
		log.debug("Untracking {}", event.getWidget().getName());

		var w = event.getWidget();
		trackedWidgets.remove(w.getId(), w.getIndex());
		dismissedWidgets.put(w.getId(), w.getIndex(), true);
	}

    public void resetTracking()
    {
        log.debug("Resetting tracked and dismissed widgets");
        trackedWidgets.clear();
        dismissedWidgets.clear();
    }

	@Subscribe
	public void onScriptIgnored(ScriptIgnored event)
	{
		log.debug("Ignoring script: {}", event.getScriptId());
		blacklist.add(event.getScriptId());
	}

	@Subscribe
	public void onScriptPreFired(ScriptPreFired event)
	{
		checkTrackedWidgets(event.getScriptId());
		scriptStack.push(event.getScriptId());
	}

	@Subscribe
	public void onScriptPostFired(ScriptPostFired event)
	{
		checkTrackedWidgets(event.getScriptId());

		if (!scriptStack.isEmpty() && scriptStack.peek() == event.getScriptId())
		{
			scriptStack.pop();
		}
	}

	@Subscribe
	public void onPostClientTick(PostClientTick event)
	{
		if (ticksSince++ < 5)
		{
			return;
		}

		ticksSince = 0;

		if (widgetPropertiesOverride.getOverrides().isEmpty())
		{
			return;
		}

		var widgets = client.getWidgetRoots();
		for (var w : widgets)
		{
			walkWidget(w);
		}
	}

	private void checkTrackedWidgets(int scriptId)
	{
		if (trackedWidgets.isEmpty() || blacklist.contains(scriptId))
		{
			return;
		}

		var painter = scriptStack.isEmpty() ? -1 : scriptStack.peek();
		var chain = new ArrayList<>(scriptStack);
		Collections.reverse(chain);

		for (var r : trackedWidgets.rowKeySet())
		{
			var parent = client.getWidget(r);

			for (var i : trackedWidgets.row(r).keySet())
			{
				var tracked = trackedWidgets.get(r, i);
				var widget = parent;
				if (i > -1 && widget != null)
				{
					widget = widget.getChild(i);
					if (widget == null)
					{
						log.debug("child is null? {} {}", i, parent.getChildren());
					}
				}

				if (!tracked.hasChanged(widget))
				{
					continue;
				}

				log.debug("{} changed for {}", widget, tracked);

				var newState = new WidgetState(r, widget);
				var change = new WidgetChanged(System.currentTimeMillis(), painter, chain, tracked, newState);

				eventBus.post(change);

				log.debug("Saving ({}, {}) = {}", r, i, newState);
				trackedWidgets.put(r, i, newState);
			}
		}
	}

	private void trackIfUncovered(Widget w)
	{
		var color = w.getTextColor();
		if (w.isHidden() || w.getOpacity() == 255 || color == 0 || color == -1)
		{
			return;
		}

		if (trackedWidgets.contains(w.getId(), w.getIndex()) || dismissedWidgets.contains(w.getId(), w.getIndex()))
		{
			return;
		}

		for (var o : widgetPropertiesOverride.getOverrides().values())
		{
			if (o.matches(w.getId(), w.getIndex()))
			{
				return;
			}
		}

		eventBus.post(new WidgetTracked(new WidgetState(w.getId(), w)));
	}

	private void walkWidget(Widget parent)
	{
		if (parent.getType() == WidgetType.RECTANGLE || parent.getType() == WidgetType.LINE)
		{
			trackIfUncovered(parent);
			return;
		}

		for (var w : parent.getStaticChildren())
		{
			walkWidget(w);
		}

		for (var w : parent.getNestedChildren())
		{
			walkWidget(w);
		}

		for (var w : parent.getDynamicChildren())
		{
			walkWidget(w);
		}
	}
}
