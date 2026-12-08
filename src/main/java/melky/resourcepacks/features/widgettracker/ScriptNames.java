/*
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

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

@Slf4j
@Singleton
public class ScriptNames
{
	private static final HttpUrl SYMBOLS = HttpUrl.parse("https://raw.githubusercontent.com/Joshua-F/osrs-dumps/master/symbols/clientscript.sym");

	@Inject
	private OkHttpClient okHttpClient;

	@Inject
	private ScheduledExecutorService executor;

	private volatile Map<Integer, String> names = Map.of();

	public void load()
	{
		executor.submit(() ->
		{
			try (Response res = okHttpClient.newCall(new Request.Builder().url(SYMBOLS).build()).execute())
			{
				if (res.code() != 200)
				{
					throw new IOException("Non-OK response code: " + res.code());
				}

				Map<Integer, String> loaded = new HashMap<>();
				for (var line : res.body().string().split("\n"))
				{
					var parts = line.split("\t");
					if (parts.length != 2)
					{
						continue;
					}

					var name = parts[1].trim();
					var comma = name.indexOf(',');
					if (comma != -1)
					{
						name = name.substring(comma + 1, name.length() - 1);
					}

					loaded.put(Integer.parseInt(parts[0]), name);
				}

				names = loaded;
				log.debug("Loaded {} script names", loaded.size());
			}
			catch (IOException | NumberFormatException e)
			{
				log.warn("Unable to load script names", e);
			}
		});
	}

	public String get(int scriptId)
	{
		return names.getOrDefault(scriptId, "unknown");
	}
}