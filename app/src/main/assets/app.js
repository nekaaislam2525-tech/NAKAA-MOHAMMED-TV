(function () {
  "use strict";

  function el(tag, className, value) {
    var node = document.createElement(tag);
    if (className) node.className = className;
    if (value !== undefined && value !== null) {
      node.textContent = String(value);
    }
    return node;
  }

  function clear(node) {
    while (node.firstChild) node.removeChild(node.firstChild);
  }

  function hasAccountSection(root) {
    var nodes = [root];
    var descendants = root.getElementsByTagName("*");
    for (var i = 0; i < descendants.length; i++) {
      nodes.push(descendants[i]);
    }

    var marker =
      /(account|profile|user|auth|login|signup|حساب|ملف شخصي|الملف الشخصي|تسجيل الدخول|إنشاء حساب|مصادقة)/i;
    for (var j = 0; j < nodes.length; j++) {
      var node = nodes[j];
      var className =
        typeof node.className === "string" ? node.className : "";
      var signature = [
        node.id,
        className,
        node.getAttribute("data-section"),
        node.getAttribute("aria-label"),
      ].join(" ");

      if (marker.test(signature)) return true;
      if (
        /^H[1-6]$/.test(node.tagName) &&
        marker.test(node.textContent || "")
      ) {
        return true;
      }
    }
    return false;
  }

  function offlineForm(fields, action) {
    var box = el("form", "tv-form", "");
    var bridgeReady =
      typeof window.AndroidSupabase === "object";
    var configured = false;
    if (bridgeReady) {
      try {
        configured =
          JSON.parse(window.AndroidSupabase.getStatus()).configured === true;
      } catch (error) {
        configured = false;
      }
    }

    var statusText = configured
      ? "أدخل بياناتك للمتابعة. يحفظ التطبيق جلسة الدخول على الهاتف لتجنب طلب كلمة المرور كل مرة، ولا يحفظ كلمة المرور نفسها."
      : "المصادقة غير مفعّلة؛ يلزم توفير إعداد Supabase.";
    box.appendChild(
      el("p", "tv-offline", statusText),
    );
    if (action === "تسجيل الدخول") box.firstChild.textContent = hasVerifiedSession() ? "حسابك محفوظ على هذا الهاتف؛ إذا أردت حساباً آخر سجّل الخروج أولاً." : statusText;

    fields.forEach(function (field) {
      var label = el("label", "tv-field", "");
      label.appendChild(el("span", "", field[0]));
      var input = document.createElement("input");
      input.type = field[1];
      input.name = field[2];
      input.required = true;
      input.disabled = !configured;
      label.appendChild(input);
      box.appendChild(label);
    });

    var button = el("button", "", configured ? action : action + " — غير متصل");
    button.type = "submit";
    button.disabled = !configured;
    box.appendChild(button);

    box.addEventListener("submit", function (event) {
      event.preventDefault();
      if (!configured || !bridgeReady) return;

      var values = {};
      fields.forEach(function (field) {
        var input = box.elements.namedItem(field[2]);
        values[field[2]] = input ? input.value : "";
      });

      var result;
      if (action === "تسجيل الدخول") {
        result = window.AndroidSupabase.signIn(
          values.email || "",
          values.password || "",
        );
      } else {
        result = window.AndroidSupabase.signUp(
          values.email || "",
          values.password || "",
          values.display_name || "",
          values.phone || "",
        );
      }

      try {
        var parsed = JSON.parse(result);
        if (!parsed.ok) {
          box.firstChild.textContent =
            parsed.error || "تعذر إكمال العملية.";
          return;
        }
        box.firstChild.textContent =
          action === "تسجيل الدخول"
            ? "تم تسجيل الدخول بنجاح."
            : (hasVerifiedSession()
                ? "تم إنشاء الحساب وحفظ بياناتك بنجاح."
                : "تم إنشاء الحساب. افتح بريدك لتأكيد التسجيل، ثم سجّل الدخول لعرض بياناتك.");
        refreshSessionAndCatalog();
        if (action === "تسجيل الدخول" && hasVerifiedSession() && window.NAKAA_TV_NAV) window.NAKAA_TV_NAV.show("home");
      } catch (error) {
        box.firstChild.textContent = "تعذر قراءة استجابة المصادقة.";
      }
    });

    return box;
  }

  function addAccountSection(main) {
    if (!main || hasAccountSection(main)) return;

    var root = el("section", "tv-account", "");
    root.id = "tv-account";
    root.setAttribute("aria-labelledby", "tv-account-title");
    root.appendChild(el("h2", "", "الحساب"));
    root.firstChild.id = "tv-account-title";

    var nav = el("div", "tv-nav", "");
    nav.setAttribute("role", "tablist");
    nav.setAttribute("aria-label", "أقسام الحساب");
    root.appendChild(nav);

    var definitions = [
      ["login", "تسجيل الدخول"],
      ["signup", "إنشاء حساب"],
      ["profile", "الملف الشخصي"],
      ["subscriptions", "الاشتراكات"],
      ["history", "سجل المشاهدة"],
      ["sources", "قائمتي الخاصة"],
    ];
    var panels = {};

    function select(name) {
      definitions.forEach(function (definition, index) {
        var active = definition[0] === name;
        panels[definition[0]].hidden = !active;
        nav.children[index].setAttribute(
          "aria-selected",
          String(active),
        );
      });
      if (name === "history" && hasVerifiedSession()) {
        refreshWatchHistory();
      }
      if (name === "sources" && hasVerifiedSession() &&
          typeof window.AndroidSupabase === "object") {
        try {
          var savedPersonalUrl = window.AndroidSupabase.getPersonalM3uUrl() || "";
          if (savedPersonalUrl) {
            personalUrl.value = savedPersonalUrl;
            personalRestore.disabled = false;
          }
        } catch (restoreError) {
          // The sources tab remains usable if local preference access fails.
        }
      }
    }

    definitions.forEach(function (definition) {
      var tab = el("button", "", definition[1]);
      tab.type = "button";
      tab.setAttribute("role", "tab");
      tab.setAttribute("data-tab", definition[0]);
      tab.addEventListener("click", function () {
        select(definition[0]);
      });
      nav.appendChild(tab);

      var panel = el("section", "tv-panel", "");
      panel.id = "tv-panel-" + definition[0];
      panel.setAttribute("role", "tabpanel");
      panels[definition[0]] = panel;
      root.appendChild(panel);
    });

    panels.login.appendChild(el("h3", "", "تسجيل الدخول"));
    panels.login.lastChild.id = "tv-login-title";
    panels.login.appendChild(
      offlineForm(
        [
          ["البريد الإلكتروني", "email", "email"],
          ["كلمة المرور", "password", "password"],
        ],
        "تسجيل الدخول",
      ),
    );

    panels.signup.appendChild(el("h3", "", "إنشاء حساب"));
    panels.signup.lastChild.id = "tv-signup-title";
    panels.signup.appendChild(
      offlineForm(
        [
          ["الاسم الظاهر", "text", "display_name"],
          ["رقم الهاتف", "tel", "phone"],
          ["البريد الإلكتروني", "email", "email"],
          ["كلمة المرور", "password", "password"],
        ],
        "إنشاء الحساب",
      ),
    );

    panels.profile.appendChild(
      el("h3", "", "الملف الشخصي"),
    );
    panels.profile.appendChild(
      el("p", "tv-profile-row", "الاسم الظاهر: —"),
    );
    panels.profile.lastChild.id = "tv-profile-name";
    panels.profile.appendChild(
      el("p", "tv-profile-row", "رقم الهاتف: —"),
    );
    panels.profile.lastChild.id = "tv-profile-phone";
    panels.profile.appendChild(
      el(
        "p",
        "tv-muted",
        "بيانات الاسم ورقم الهاتف محفوظة في حسابك وتظهر هنا بعد تسجيل الدخول.",
      ),
    );

    panels.subscriptions.appendChild(
      el("h3", "", "الاشتراكات"),
    );
    panels.subscriptions.appendChild(el("div", "", ""));
    panels.subscriptions.lastChild.id = "tv-subscription-list";
    panels.subscriptions.appendChild(el("h3", "", "طلبات الدفع"));
    panels.subscriptions.appendChild(el("div", "", ""));
    panels.subscriptions.lastChild.id = "tv-payment-list";
    panels.subscriptions.appendChild(
      el(
        "p",
        "tv-offline",
        "طلبات الاشتراك والدفع تبقى معلّقة حتى تراجعها الإدارة وتؤكدها.",
      ),
    );

    panels.history.appendChild(
      el("h3", "", "سجل المشاهدة"),
    );
    panels.history.appendChild(el("p", "tv-muted", "آخر 50 مشاهدة محفوظة في حسابك السحابي."));
    var historyRefresh = el("button", "tv-admin-button", "⟳ تحديث سجل المشاهدة");
    historyRefresh.type = "button";
    panels.history.appendChild(historyRefresh);
    var historyStatus = el("p", "tv-offline", "اضغط تحديث لعرض أحدث السجلات.");
    historyStatus.setAttribute("aria-live", "polite");
    panels.history.appendChild(historyStatus);
    panels.history.appendChild(el("div", "", ""));
    panels.history.lastChild.id = "tv-watch-history-list";

    function refreshWatchHistory() {
      if (!hasVerifiedSession() || typeof window.AndroidSupabase !== "object" ||
          typeof window.AndroidSupabase.getAccount !== "function") {
        historyStatus.textContent = "سجّل الدخول أولاً لعرض سجل المشاهدة.";
        return;
      }
      historyRefresh.disabled = true;
      historyStatus.textContent = "جارٍ تحميل سجل المشاهدة...";
      try {
        var account = JSON.parse(window.AndroidSupabase.getAccount());
        if (!account || !account.ok) {
          throw new Error(account && account.error ? account.error : "تعذر تحميل سجل المشاهدة.");
        }
        renderAccount(account);
        var count = Array.isArray(account.history) ? account.history.length : 0;
        historyStatus.textContent = count
          ? "تم تحديث السجل بنجاح • " + count + " مشاهدة محفوظة."
          : "لا توجد مشاهدات محفوظة في حسابك حتى الآن.";
      } catch (historyError) {
        historyStatus.textContent = historyError && historyError.message
          ? historyError.message : "تعذر تحديث السجل. تحقق من الإنترنت ثم أعد المحاولة.";
      } finally {
        historyRefresh.disabled = false;
      }
    }
    historyRefresh.addEventListener("click", refreshWatchHistory);

    panels.sources.appendChild(el("h3", "", "قائمة IPTV الخاصة بي"));
    panels.sources.appendChild(el("p", "tv-muted", "أدخل رابط M3U/M3U8 قانونياً تملكه أو اشتركت فيه. القائمة تُحمّل على هذا الهاتف فقط ولا تُنشر للزبائن الآخرين."));
    var personalForm = el("form", "tv-form", "");
    var personalLabel = el("label", "tv-field", "");
    personalLabel.appendChild(el("span", "", "رابط قائمة M3U عبر HTTPS"));
    var personalUrl = document.createElement("input"); personalUrl.type = "url"; personalUrl.placeholder = "https://example.com/my-playlist.m3u"; personalUrl.required = true;
    personalLabel.appendChild(personalUrl); personalForm.appendChild(personalLabel);
    var personalFileLabel = el("label", "tv-field", "أو اختر ملف قائمة M3U / M3U8 من الهاتف");
    var personalFile = document.createElement("input"); personalFile.type = "file"; personalFile.accept = ".m3u,.m3u8,audio/x-mpegurl,application/vnd.apple.mpegurl"; personalFileLabel.appendChild(personalFile); personalForm.appendChild(personalFileLabel);
    var personalLoad = el("button", "tv-admin-button", "تحميل قائمتي"); personalLoad.type = "submit"; personalForm.appendChild(personalLoad);
    var personalRestore = el("button", "tv-admin-button", "إعادة تحميل آخر قائمة"); personalRestore.type = "button"; personalRestore.disabled = true; personalForm.appendChild(personalRestore);
    var personalClear = el("button", "tv-logout", "حذف القائمة والروابط المحفوظة"); personalClear.type = "button"; personalForm.appendChild(personalClear);
    panels.sources.appendChild(personalForm);
    var personalStatus = el("p", "tv-offline", "القائمة الشخصية غير محمّلة."); panels.sources.appendChild(personalStatus);
    try {
      if (hasVerifiedSession() && typeof window.AndroidSupabase === "object") {
        personalUrl.value = window.AndroidSupabase.getPersonalM3uUrl() || "";
        personalRestore.disabled = !personalUrl.value;
      }
    } catch (restoreError) { personalStatus.textContent = "تعذر استعادة رابط القائمة المحفوظ."; }
    personalRestore.addEventListener("click", function() {
      if (!personalUrl.value) return;
      if (typeof personalForm.requestSubmit === "function") personalForm.requestSubmit();
      else personalLoad.click();
    });
    personalClear.addEventListener("click", function() {
      if (typeof window.AndroidSupabase !== "object") return;
      try {
        var cleared = JSON.parse(window.AndroidSupabase.clearPersonalM3uUrl());
        if (cleared.ok) {
          if (typeof window.AndroidSupabase.clearPersonalChannels === "function") window.AndroidSupabase.clearPersonalChannels();
          personalUrl.value = ""; personalRestore.disabled = true;
          personalStatus.textContent = "تم حذف القائمة وروابط القنوات المحفوظة من هذا الهاتف.";
          clear(personalList); savePersonalChannels([]); refreshSessionAndCatalog();
        }
        else personalStatus.textContent = cleared.error || "تعذر حذف الرابط.";
      } catch (clearError) { personalStatus.textContent = "تعذر حذف الرابط المحفوظ."; }
    });
    var personalSearch = document.createElement("input");
    personalSearch.type = "search";
    personalSearch.placeholder = "ابحث عن قناة بالاسم أو الفئة...";
    personalSearch.setAttribute("aria-label", "البحث في قائمتي الخاصة");
    personalSearch.className = "tv-search";
    panels.sources.appendChild(personalSearch);
    function addPersonalChannelLogo(row, logoUrl) {
      if (!logoUrl || typeof logoUrl !== "string") return;
      try {
        var parsedLogo = new URL(logoUrl);
        if (parsedLogo.protocol !== "https:") return;
        var logo = document.createElement("img");
        logo.src = parsedLogo.href;
        logo.alt = "";
        logo.loading = "lazy";
        logo.referrerPolicy = "no-referrer";
        logo.style.width = "42px";
        logo.style.height = "42px";
        logo.style.objectFit = "contain";
        logo.style.marginInlineEnd = "10px";
        logo.onerror = function() { logo.hidden = true; };
        row.insertBefore(logo, row.firstChild);
      } catch (logoError) { /* Ignore invalid optional logos. */ }
    }
    var personalList = el("div", "", ""); panels.sources.appendChild(personalList);
    function savePersonalChannels(channels) {
      var safeChannels = Array.isArray(channels) ? channels.slice(0,300) : [];
      try { localStorage.setItem("nakaa_tv_personal_m3u_v1", JSON.stringify(safeChannels)); } catch (e) {}
      try {
        if (window.AndroidSupabase && typeof window.AndroidSupabase.savePersonalChannels === "function") {
          var saved = JSON.parse(window.AndroidSupabase.savePersonalChannels(JSON.stringify(safeChannels)));
          if (!saved.ok) personalStatus.textContent = saved.error || "تعذر حفظ الروابط بشكل دائم.";
        }
      } catch (e) { personalStatus.textContent = "تعذر حفظ الروابط بشكل دائم على الهاتف."; }
    }
    function restorePersonalChannels() {
      try {
        if (window.AndroidSupabase && typeof window.AndroidSupabase.getPersonalChannels === "function") {
          var restored = JSON.parse(window.AndroidSupabase.getPersonalChannels());
          if (restored.ok && Array.isArray(restored.channels) && restored.channels.length) {
            try { localStorage.setItem("nakaa_tv_personal_m3u_v1", JSON.stringify(restored.channels)); } catch (e) {}
            return restored.channels;
          }
        }
      } catch (e) {}
      try { return JSON.parse(localStorage.getItem("nakaa_tv_personal_m3u_v1") || "[]"); } catch (e) { return []; }
    }
    personalFile.addEventListener("change", function() {
      var file = personalFile.files && personalFile.files[0]; if (!file) return;
      if (!/\.(m3u|m3u8)$/i.test(file.name)) { personalStatus.textContent = "اختر ملفاً بامتداد M3U أو M3U8."; personalFile.value = ""; return; }
      if (file.size > 2 * 1024 * 1024) { personalStatus.textContent = "حجم الملف أكبر من 2 ميغابايت."; personalFile.value = ""; return; }
      var reader = new FileReader();
      reader.onload = function() {
        try {
          var lines = String(reader.result || "").replace(/^\uFEFF/, "").split(/\r?\n/);
          var parsed = [], info = "";
          lines.forEach(function(line) {
            line = line.trim();
            if (line.indexOf("#EXTINF") === 0) info = line;
            else if (/^https:\/\//i.test(line) && info) {
              var nameMatch = info.match(/,(.*)$/); var name = nameMatch ? nameMatch[1].trim() : "قناة";
              var groupMatch = info.match(/group-title=["']([^"']*)["']/i);
              var logoMatch = info.match(/tvg-logo=["']([^"']*)["']/i);
              parsed.push({name:name || "قناة",category:groupMatch ? groupMatch[1] : "عام",logo:logoMatch ? logoMatch[1] : "",quality:"auto",url:line}); info = "";
            } else if (line && line.charAt(0) !== "#") info = "";
          });
          if (!parsed.length) throw new Error("لم نعثر على قنوات بروابط HTTPS داخل الملف.");
          if (parsed.length > 300) parsed = parsed.slice(0,300);
          savePersonalChannels(parsed);
          personalStatus.textContent = "تم استيراد " + parsed.length + " قناة من الملف وربطها بصفحة القنوات الرئيسية.";
          personalList.textContent = "تم حفظ القائمة على هذا الهاتف. افتح صفحة «القنوات» لعرضها وتشغيلها.";
          refreshSessionAndCatalog();
        } catch (error) { personalStatus.textContent = error.message || "تعذر قراءة ملف القائمة."; }
      };
      reader.onerror = function() { personalStatus.textContent = "تعذر قراءة الملف من الهاتف."; };
      reader.readAsText(file);
    });
    personalSearch.addEventListener("input", function() {
      var query = personalSearch.value.trim().toLocaleLowerCase();
      Array.prototype.forEach.call(personalList.children, function(row) {
        row.hidden = query.length > 0 && (row.textContent || "").toLocaleLowerCase().indexOf(query) < 0;
      });
    });
    personalForm.addEventListener("submit", function(event) {
      event.preventDefault();
      if (!hasVerifiedSession()) { personalStatus.textContent = "سجّل الدخول إلى حسابك أولاً."; return; }
      if (typeof window.AndroidSupabase !== "object") { personalStatus.textContent = "مشغّل التطبيق غير متاح."; return; }
      personalLoad.disabled = true; personalStatus.textContent = "جارٍ تحميل وفحص القائمة..."; clear(personalList);
      try {
        var loaded = JSON.parse(window.AndroidSupabase.loadPersonalM3u(personalUrl.value.trim()));
        if (!loaded.ok) personalStatus.textContent = loaded.error || "تعذر تحميل القائمة.";
        else {
          savePersonalChannels(loaded.channels);
          personalStatus.textContent = "تم تحميل " + loaded.count + " قناة وربطها بصفحة القنوات الرئيسية. حُفظ رابط القائمة لهذا الحساب لاستعادتها لاحقاً.";
          refreshSessionAndCatalog();
          personalRestore.disabled = false;
          loaded.channels.forEach(function(channel) {
            var row = el("article", "card", ""); addPersonalChannelLogo(row, channel.logo); row.appendChild(el("strong", "", channel.name || "قناة"));
            row.appendChild(el("p", "tv-muted", "الفئة: " + (channel.category || "عام") + " • الجودة: " + (channel.quality || "تلقائي")));
            var playPersonal = el("button", "tv-admin-button", "مشاهدة"); playPersonal.type = "button";
            playPersonal.addEventListener("click", function() {
              try { var opened = JSON.parse(window.AndroidSupabase.openStreams(JSON.stringify([channel.url]))); personalStatus.textContent = opened.ok ? "جارٍ فتح القناة في المشغّل الداخلي." : (opened.error || "تعذر تشغيل القناة."); }
              catch(e) { personalStatus.textContent = "تعذر تشغيل القناة على هذا الجهاز."; }
            });
            row.appendChild(playPersonal); personalList.appendChild(row);
          });
        }
      } catch(error) { personalStatus.textContent = "تعذر قراءة القائمة. تحقق من الرابط واتصال الإنترنت."; }
      personalLoad.disabled = false;
    });

    var restoredChannels = restorePersonalChannels();
    if (Array.isArray(restoredChannels) && restoredChannels.length) {
      restoredChannels.forEach(function(channel) {
        if (!channel || typeof channel.url !== "string") return;
        var row = el("article", "card", "");
        addPersonalChannelLogo(row, channel.logo);
        row.appendChild(el("strong", "", channel.name || "قناة محفوظة"));
        row.appendChild(el("p", "tv-muted", "رابط محفوظ على هذا الهاتف"));
        var playSaved = el("button", "tv-admin-button", "مشاهدة"); playSaved.type = "button";
        playSaved.addEventListener("click", function() {
          try { var opened = JSON.parse(window.AndroidSupabase.openStreams(JSON.stringify([channel.url]))); personalStatus.textContent = opened.ok ? "جارٍ فتح القناة في المشغّل الداخلي." : (opened.error || "تعذر تشغيل القناة."); }
          catch (e) { personalStatus.textContent = "تعذر تشغيل الرابط المحفوظ."; }
        });
        row.appendChild(playSaved); personalList.appendChild(row);
      });
      personalStatus.textContent = "تمت استعادة " + restoredChannels.length + " قناة محفوظة.";
    }
    var xtreamTitle = el("h3", "", "اشتراك Xtream الخاص بي"); panels.sources.appendChild(xtreamTitle);
    panels.sources.appendChild(el("p", "tv-muted", "أدخل بيانات اشتراكك القانوني من مزوّد الخدمة. لا يحفظ التطبيق كلمة المرور؛ تُستخدم فقط لجلب القنوات في هذه الجلسة."));
    var xtreamForm = el("form", "tv-form", "");
    function xtreamField(labelText, type, placeholder) { var label = el("label", "tv-field", ""); label.appendChild(el("span", "", labelText)); var input = document.createElement("input"); input.type = type; input.placeholder = placeholder; input.required = true; label.appendChild(input); xtreamForm.appendChild(label); return input; }
    var xtreamServer = xtreamField("رابط الخادم HTTP أو HTTPS", "text", "http://provider.example:8080");
    var xtreamUser = xtreamField("اسم المستخدم", "text", "اسم المستخدم");
    var xtreamPass = xtreamField("كلمة المرور", "password", "كلمة المرور");
    var xtreamLoad = el("button", "tv-admin-button", "تحميل قنوات الاشتراك"); xtreamLoad.type = "button"; xtreamForm.appendChild(xtreamLoad); panels.sources.appendChild(xtreamForm);
    xtreamLoad.addEventListener("click", function() {
      if (!xtreamServer.value.trim() || !xtreamUser.value.trim() || !xtreamPass.value) {
        personalStatus.textContent = "أدخل رابط الخادم واسم المستخدم وكلمة المرور أولاً."; return;
      }
      if (!hasVerifiedSession()) { personalStatus.textContent = "سجّل الدخول إلى حسابك أولاً ثم أعد المحاولة."; return; }
      if (!window.AndroidSupabase || typeof window.AndroidSupabase.loadPersonalXtream !== "function") {
        personalStatus.textContent = "ميزة Xtream غير متاحة في هذه النسخة. حدّث التطبيق ثم أعد المحاولة."; return;
      }
      xtreamLoad.disabled = true; xtreamLoad.textContent = "جارٍ الاتصال..."; personalStatus.textContent = "جارٍ الاتصال بمزوّد الاشتراك..."; clear(personalList);
      try {
        var server = xtreamServer.value.trim().replace(/\/player_api\.php\/?$/i, "").replace(/\/$/, "");
        var xtream = JSON.parse(window.AndroidSupabase.loadPersonalXtream(server, xtreamUser.value.trim(), xtreamPass.value));
        if (!xtream.ok) personalStatus.textContent = xtream.error || "تعذر تحميل اشتراك Xtream.";
        else if (!Array.isArray(xtream.channels) || !xtream.channels.length) personalStatus.textContent = "اتصل الخادم لكن لم يُرجع قنوات مباشرة.";
        else {
          savePersonalChannels(xtream.channels);
          personalStatus.textContent = "تم تحميل " + xtream.count + " قناة وربطها بصفحة القنوات الرئيسية. كلمة المرور لم تُحفظ في التطبيق.";
          refreshSessionAndCatalog();
          xtream.channels.forEach(function(channel) {
            var row = el("article", "card", ""); addPersonalChannelLogo(row, channel.logo); row.appendChild(el("strong", "", channel.name || "قناة"));
            row.appendChild(el("p", "tv-muted", "الفئة: " + (channel.category || "عام")));
            var playXtream = el("button", "tv-admin-button", "مشاهدة"); playXtream.type = "button";
            playXtream.addEventListener("click", function() { try { var opened = JSON.parse(window.AndroidSupabase.openStreams(JSON.stringify([channel.url]))); personalStatus.textContent = opened.ok ? "جارٍ فتح القناة في المشغّل الداخلي." : (opened.error || "تعذر تشغيل القناة."); } catch(e) { personalStatus.textContent = "تعذر تشغيل القناة."; } });
            row.appendChild(playXtream); personalList.appendChild(row);
          });
          xtreamPass.value = "";
        }
      } catch(error) { personalStatus.textContent = "تعذر تنفيذ طلب Xtream: " + (error && error.message ? error.message : "تحقق من بيانات الاشتراك والاتصال."); }
      xtreamLoad.disabled = false; xtreamLoad.textContent = "تحميل قنوات الاشتراك";
    });

    panels.profile.appendChild(el("button", "tv-logout", "تسجيل الخروج والدخول بحساب آخر"));
    panels.profile.lastChild.type = "button";
    panels.profile.lastChild.addEventListener("click", function () {
      if (typeof window.AndroidSupabase !== "object") return;
      var signedOut = window.AndroidSupabase.signOut();
      updateAccountStatus();
      var loginMessage = document.querySelector("#tv-panel-login .tv-offline");
      if (loginMessage) loginMessage.textContent = "تم تسجيل الخروج من الحساب. يمكنك الآن إدخال حساب آخر.";
      try { refreshSessionAndCatalog(); } catch (refreshError) {}
      panels.profile.querySelectorAll(".tv-profile-row").forEach(function (row) {
        row.textContent = row.id === "tv-profile-name" ? "الاسم الظاهر: —" : "رقم الهاتف: —";
      });
      select("login");
    });

    main.appendChild(root);
    select("login");
  }


  function isAdminSession() {
    if (typeof window.AndroidSupabase !== "object") return false;
    try {
      return JSON.parse(window.AndroidSupabase.getStatus()).admin === true;
    } catch (error) { return false; }
  }

  function addAdminSection(main) {
    if (!main || document.getElementById("tv-admin-view")) return;
    var root = el("section", "tv-admin-view tv-account", "");
    root.id = "tv-admin-view";
    root.hidden = true;
    root.appendChild(el("h2", "", "إدارة المشتركين"));
    root.appendChild(el("p", "tv-muted",
      "هذه اللوحة للمسؤول فقط. يمكنك مراجعة الطلبات أو إضافة اشتراك لحساب مسجل مسبقاً."));
    var form = el("form", "tv-admin-form", "");
    form.id = "tv-admin-add-form";
    form.appendChild(el("h3", "", "إضافة مشترك يدوياً"));
    function field(labelText, name, type, placeholder) {
      var label = el("label", "tv-field", "");
      label.appendChild(el("span", "", labelText));
      var input = document.createElement("input");
      input.name = name; input.type = type; input.required = true;
      if (placeholder) input.placeholder = placeholder;
      label.appendChild(input); form.appendChild(label);
      return input;
    }
    field("معرّف حساب المشترك (User ID)", "user_id", "text", "UUID لحساب مسجل في التطبيق");
    var planLabel = el("label", "tv-field", "الخطة");
    var plan = document.createElement("select"); plan.name = "plan_code";
    [["free","مجانية"],["pro","PRO — 300 دج شهرياً"]].forEach(function(item) {
      var option = document.createElement("option"); option.value=item[0]; option.textContent=item[1]; plan.appendChild(option);
    });
    planLabel.appendChild(plan); form.appendChild(planLabel);
    var days = field("مدة الاشتراك بالأيام", "days", "number", "30");
    days.value = "30"; days.min = "1"; days.max = "3650";
    var addStatus = el("p", "tv-admin-status", ""); form.appendChild(addStatus);
    var addButton = el("button", "tv-admin-button", "إضافة وتفعيل المشترك");
    addButton.type="submit"; form.appendChild(addButton);
    form.addEventListener("submit", function(event) {
      event.preventDefault();
      if (!isAdminSession() || typeof window.AndroidSupabase !== "object") {
        addStatus.textContent="هذه العملية متاحة للمسؤول بعد تسجيل الدخول بحسابه الإداري فقط."; return;
      }
      addButton.disabled=true; addStatus.textContent="جارٍ إضافة الاشتراك...";
      try {
        var result=JSON.parse(window.AndroidSupabase.adminCreateSubscription(
          form.elements.user_id.value.trim(), plan.value, Number(days.value)
        ));
        addStatus.textContent=result.ok ? "تم إنشاء الاشتراك وتفعيله." : (result.error || "تعذرت الإضافة.");
        if(result.ok){ form.reset(); days.value="30"; refreshSessionAndCatalog(); }
      } catch(error){ addStatus.textContent="تعذر الاتصال بالخدمة."; }
      addButton.disabled=false;
    });
    root.appendChild(form);
    var iptv = el("section", "tv-admin-form", "");
    iptv.appendChild(el("h3", "", "إضافة قائمة IPTV (M3U / M3U8)"));
    iptv.appendChild(el("p", "tv-muted", "أدخل رابط قائمة بث تملك حق استخدامها. تُضاف القنوات تلقائياً."));
    var playlistLabel = el("label", "tv-field", "رابط قائمة IPTV");
    var playlistUrl = document.createElement("input");
    playlistUrl.type = "url"; playlistUrl.placeholder = "https://example.com/playlist.m3u";
    playlistUrl.required = true; playlistLabel.appendChild(playlistUrl); iptv.appendChild(playlistLabel);
    var playlistStatus = el("p", "tv-admin-status", "");
    var presetLists = [
      {name:"القائمة الشاملة (Free-TV)", url:"https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8", category:"عام"},
      {name:"الأخبار", url:"https://iptv-org.github.io/iptv/categories/news.m3u", category:"القنوات الإخبارية"},
      {name:"الوثائقيات", url:"https://iptv-org.github.io/iptv/categories/documentary.m3u", category:"القنوات الوثائقية"},
      {name:"الأطفال والكرتون", url:"https://iptv-org.github.io/iptv/categories/kids.m3u", category:"قنوات الأطفال والكرتون"},
      {name:"الترفيه العام", url:"https://iptv-org.github.io/iptv/categories/entertainment.m3u", category:"قنوات الترفيه"},
      {name:"القنوات الفرنسية", url:"https://iptv-org.github.io/iptv/languages/fra.m3u", category:"القنوات الفرنسية"}
    ];
    function importPlaylist(address, category, button) {
      if (!isAdminSession() || typeof window.AndroidSupabase !== "object") { playlistStatus.textContent = "الدخول بحساب المسؤول مطلوب."; return; }
      if (!/^https:\/\//i.test(address)) { playlistStatus.textContent = "يجب أن يبدأ الرابط بـ HTTPS."; return; }
      button.disabled = true;
      playlistStatus.textContent = "جارٍ تحميل " + category + " وفحص روابط البث...";
      try {
        var imported = JSON.parse(window.AndroidSupabase.adminImportM3u(address, category));
        playlistStatus.textContent = imported.ok
          ? ("اكتمل الاستيراد: " + imported.imported + " قناة، تم تجاوز " + imported.skipped + "، وأُنشئ " + (imported.categories_created || 0) + " تصنيف.")
          : (imported.error || "تعذر استيراد القائمة.");
        if (imported.ok) refreshSessionAndCatalog();
      } catch (error) { playlistStatus.textContent = "تعذر الاتصال أو قراءة القائمة."; }
      button.disabled = false;
    }
    var presetsTitle = el("h4", "", "قوائم جاهزة للاستيراد");
    iptv.appendChild(presetsTitle);
    presetLists.forEach(function(item) {
      var presetButton = el("button", "tv-admin-button", "استيراد " + item.name);
      presetButton.type = "button";
      presetButton.addEventListener("click", function() {
        importPlaylist(item.url, item.category, presetButton);
      });
      iptv.appendChild(presetButton);
    });
    var customButton = el("button", "tv-admin-button", "استيراد الرابط الذي أدخلته");
    customButton.type = "button";
    customButton.addEventListener("click", function() {
      importPlaylist(playlistUrl.value.trim(), "عام", customButton);
    });
    iptv.appendChild(customButton);
    var refreshPlaylistButton = el("button", "tv-admin-button", "فحص وتحديث روابط القنوات الآن");
    refreshPlaylistButton.type = "button";
    refreshPlaylistButton.addEventListener("click", function() {
      var address = playlistUrl.value.trim();
      if (!address) {
        playlistStatus.textContent = "أدخل رابط قائمة M3U أو M3U8 أولاً حتى يمكن فحص التغييرات.";
        playlistUrl.focus();
        return;
      }
      importPlaylist(address, "عام", refreshPlaylistButton);
    });
    iptv.appendChild(refreshPlaylistButton);
    iptv.appendChild(playlistStatus);
    root.appendChild(iptv);
    root.appendChild(el("h3", "", "إحصائيات الزبائن"));
    var stats=el("div","tv-admin-stats",""); stats.id="tv-admin-stats";
    var registered=el("article","tv-profile-row",""); registered.id="tv-admin-registered-count";
    var online=el("article","tv-profile-row",""); online.id="tv-admin-online-count";
    stats.appendChild(registered); stats.appendChild(online); root.appendChild(stats);
    root.appendChild(el("h3", "", "الزبائن المسجلون بالأسماء"));
    var customers=el("div","", ""); customers.id="tv-admin-customers"; root.appendChild(customers);
    root.appendChild(el("h3", "", "طلبات الاشتراك والمشتركون"));
    var subscriptions=el("div","", ""); subscriptions.id="tv-admin-subscriptions"; root.appendChild(subscriptions);
    root.appendChild(el("h3", "", "طلبات الدفع"));
    var payments=el("div","", ""); payments.id="tv-admin-payments"; root.appendChild(payments);
    main.appendChild(root);
  }


  function setupPersonalAds() {
    var home = document.getElementById("tv-home-view");
    var admin = document.getElementById("tv-admin-view");
    if (!home || !admin || document.getElementById("tv-personal-ad")) return;
    var currentAd = {};
    var slot = el("section", "tv-personal-ad", "");
    slot.id = "tv-personal-ad";
    home.insertBefore(slot, home.firstChild);

    function render() {
      var ad = currentAd || {};
      clear(slot);
      if (ad.active && (ad.title || ad.body || ad.image_url)) {
        slot.appendChild(el("span", "tv-ad-label", "إعلان"));
        if (ad.image_url) {
          var mediaUrl = String(ad.image_url);
          var cleanMediaUrl = mediaUrl.split("?")[0].split("#")[0].toLowerCase();
          var isVideo = /\\.(mp4|webm|ogv|m3u8)$/.test(cleanMediaUrl);
          if (isVideo) {
            var video = document.createElement("video");
            video.className = "tv-ad-video";
            video.src = mediaUrl;
            video.controls = true;
            video.playsInline = true;
            video.preload = "metadata";
            video.setAttribute("aria-label", ad.title || "فيديو الإعلان");
            slot.appendChild(video);
          } else {
            var img = document.createElement("img");
            img.className = "tv-ad-image";
            img.src = mediaUrl;
            img.alt = ad.title || "صورة الإعلان";
            img.loading = "lazy";
            slot.appendChild(img);
          }
        }
        if (ad.title) slot.appendChild(el("h3", "tv-ad-title", ad.title));
        if (ad.body) slot.appendChild(el("p", "tv-ad-body", ad.body));
        if (ad.target_url) {
          var link = el("a", "tv-ad-link", "عرض التفاصيل");
          link.href = ad.target_url;
          link.target = "_blank";
          link.rel = "noopener noreferrer";
          slot.appendChild(link);
        }
      } else {
        slot.appendChild(el("span", "tv-ad-label", "مساحة إعلانية"));
        slot.appendChild(el("p", "tv-ad-empty", "تابع إعلاناتنا وعروضنا هنا."));
      }
    }

    var panel = el("section", "tv-ad-admin", "");
    panel.id = "tv-ad-admin";
    panel.appendChild(el("h3", "", "إدارة إعلاني الخاص"));
    panel.appendChild(el("p", "tv-muted", "أضف صورة أو فيديو برابط مباشر HTTPS. يدعم JPG وPNG وWebP وGIF وMP4 وWebM؛ ثم فعّل الإعلان ليظهر للمشاهدين."));
    var form = el("form", "tv-ad-form", "");
    function field(labelText, name, type, placeholder) {
      var label = el("label", "tv-field", "");
      label.appendChild(el("span", "", labelText));
      var input = document.createElement("input");
      input.name = name;
      input.type = type;
      input.placeholder = placeholder || "";
      label.appendChild(input);
      form.appendChild(label);
      return input;
    }
    var title = field("عنوان الإعلان", "title", "text", "عرض خاص");
    var body = field("نص الإعلان", "body", "text", "اكتب وصفاً قصيراً");
    var image = field("رابط صورة أو فيديو الإعلان (اختياري)", "image", "url", "رابط HTTPS مباشر لصورة أو MP4/WebM");
    var url = field("رابط عند الضغط (اختياري)", "link", "url", "https://...");
    var toggle = el("label", "tv-ad-toggle", "");
    var active = document.createElement("input");
    active.type = "checkbox";
    toggle.appendChild(active);
    toggle.appendChild(el("span", "", "إظهار الإعلان للمشاهدين"));
    form.appendChild(toggle);
    var status = el("p", "tv-ad-status", "جارٍ تحميل الإعلان...");
    form.appendChild(status);
    var actions = el("div", "tv-ad-actions", "");
    var save = el("button", "tv-admin-button", "حفظ الإعلان");
    save.type = "submit";
    var hide = el("button", "tv-admin-button tv-admin-danger", "إخفاء الإعلان");
    hide.type = "button";
    actions.appendChild(save);
    actions.appendChild(hide);
    form.appendChild(actions);

    function saveToDatabase(show) {
      if (!isAdminSession() || typeof window.AndroidSupabase !== "object") {
        status.textContent = "الدخول بحساب المسؤول مطلوب.";
        return;
      }
      save.disabled = true;
      hide.disabled = true;
      status.textContent = "جارٍ حفظ الإعلان في قاعدة البيانات...";
      try {
        var response = JSON.parse(window.AndroidSupabase.adminSavePersonalAd(
          title.value.trim(), body.value.trim(), image.value.trim(), url.value.trim(), show
        ));
        if (!response.ok) {
          status.textContent = response.error || "تعذر حفظ الإعلان.";
        } else {
          currentAd = response.ad || {};
          active.checked = currentAd.active === true;
          status.textContent = show ? "تم حفظ الإعلان ونشره للمشاهدين." : "تم حفظ الإعلان وإخفاؤه عن المشاهدين.";
          render();
        }
      } catch (error) {
        status.textContent = "تعذر الاتصال بقاعدة البيانات.";
      }
      save.disabled = false;
      hide.disabled = false;
    }

    form.addEventListener("submit", function (event) {
      event.preventDefault();
      saveToDatabase(active.checked);
    });
    hide.addEventListener("click", function () {
      active.checked = false;
      saveToDatabase(false);
    });
    panel.appendChild(form);
    admin.appendChild(panel);

    try {
      if (typeof window.AndroidSupabase !== "object") {
        status.textContent = "اتصال قاعدة البيانات غير متاح.";
        render();
        return;
      }
      var response = JSON.parse(window.AndroidSupabase.getPersonalAd());
      if (!response.ok) {
        status.textContent = response.error || "تعذر تحميل الإعلان.";
        render();
        return;
      }
      currentAd = response.ad || {};
      title.value = currentAd.title || "";
      body.value = currentAd.body || "";
      image.value = currentAd.image_url || "";
      url.value = currentAd.target_url || "";
      active.checked = currentAd.active === true;
      status.textContent = isAdminSession() ? "الإعلان متصل بقاعدة البيانات." : "";
      render();
    } catch (error) {
      status.textContent = "تعذر تحميل الإعلان من قاعدة البيانات.";
      render();
    }
  }


  function setupSmartAssistant(main) {
    if (!main || document.getElementById("tv-smart-assistant-view")) return;
    var root = el("section", "tv-smart-assistant", "");
    root.id = "tv-smart-assistant-view";
    root.hidden = true;
    root.appendChild(el("h2", "", "✨ المساعد الذكي N&M"));
    root.appendChild(el("p", "tv-muted", "مساعد داخل التطبيق يرشدك إلى القنوات وإعدادات المشاهدة ويشخّص المشاكل الشائعة. يعمل محلياً دون إرسال بيانات حسابك."));
    var form = el("form", "tv-smart-form", "");
    var input = document.createElement("input");
    input.type = "search";
    input.placeholder = "اكتب سؤالك: كيف أشغّل M3U؟";
    input.setAttribute("aria-label", "اكتب سؤالك للمساعد الذكي");
    form.appendChild(input);
    var ask = el("button", "tv-admin-button", "اسأل المساعد");
    ask.type = "submit";
    form.appendChild(ask);
    root.appendChild(form);
    var answer = el("div", "tv-smart-answer", "مرحباً! اسألني عن القنوات أو Xtream أو M3U أو التحديث أو مشاكل التشغيل.");
    answer.setAttribute("role", "status");
    answer.setAttribute("aria-live", "polite");
    root.appendChild(answer);
    var suggestions = el("div", "tv-smart-suggestions", "");
    ["كيف أضيف قائمة M3U؟","كيف أستعمل Xtream؟","القنوات لا تعمل","كيف أحدث التطبيق؟"].forEach(function(q) {
      var b = el("button", "tv-smart-chip", q); b.type = "button";
      b.addEventListener("click", function(){ input.value=q; form.dispatchEvent(new Event("submit",{bubbles:true,cancelable:true})); });
      suggestions.appendChild(b);
    });
    root.appendChild(suggestions);
    function openView(name) {
      var button = document.querySelector('[data-main-view="' + name + '"]');
      if (button) button.click();
    }
    function respond(q) {
      var t = String(q || "").toLocaleLowerCase();
      if (/m3u|قائمة|ملف/.test(t)) {
        answer.textContent = "لإضافة قائمة: افتح «حسابي» ثم «قائمتي الخاصة»، أدخل رابط HTTPS لقائمة تملكها أو اختر ملف M3U/M3U8 من هاتفك، ثم اضغط «تحميل قائمتي». القوائم الشخصية تبقى على جهازك.";
        answer.appendChild(el("button","tv-smart-action","فتح حسابي")); answer.lastChild.addEventListener("click",function(){openView("account");});
      } else if (/xtream|اكسترام|إكسترام/.test(t)) {
        answer.textContent = "افتح «حسابي» ثم «قائمتي الخاصة» وأدخل عنوان خادم مزوّدك واسم المستخدم وكلمة المرور. استخدم بيانات اشتراك تملكه. لا تشارك كلمة المرور مع أحد.";
        answer.appendChild(el("button","tv-smart-action","فتح حسابي")); answer.lastChild.addEventListener("click",function(){openView("account");});
      } else if (/تحديث|update|زر/.test(t)) {
        answer.textContent = "من إعدادات التطبيق يمكنك تحديث ملفات الواجهة أو فتح صفحة تنزيل APK الرسمي. تحديث ملفات الواجهة لا يثبت APK جديداً؛ يجب تنزيل الإصدار الرسمي وتثبيته بشكل منفصل.";
        var settings = document.getElementById("tv-settings-open"); if(settings){var b=el("button","tv-smart-action","فتح الإعدادات");b.addEventListener("click",function(){settings.click();});answer.appendChild(b);}
      } else if (/لا تعمل|لا يشتغل|خطأ|بث|تشغيل|تقطيع|رابط/.test(t)) {
        answer.textContent = "جرّب التأكد من الإنترنت، ثم اختبر الرابط في مزوّدك. روابط HTTPS وM3U8 الصالحة تعمل حسب دعم المصدر والمنطقة. إذا ظهر خطأ DNS فتأكد من كتابة عنوان الخادم كاملاً، وإذا ظهر 403 أو 404 فقد يكون الرابط منتهياً أو غير مصرح به.";
        answer.appendChild(el("button","tv-smart-action","فتح القنوات")); answer.lastChild.addEventListener("click",function(){openView("channels");});
      } else if (/مباراة|مباريات|نتائج|كرة|رياضة/.test(t)) {
        answer.textContent = "يمكنك متابعة المباريات المباشرة والمواعيد والنتائج من مركز المباريات، مع تحديث دوري للبيانات.";
        answer.appendChild(el("button","tv-smart-action","فتح المباريات")); answer.lastChild.addEventListener("click",function(){openView("matches");});
      } else if (/قناة|قنوات|بحث/.test(t)) {
        answer.textContent = "افتح القنوات واختر التصنيف المناسب. يمكنك البحث عن اسم القناة في مربع البحث أعلى القائمة إذا كان متاحاً.";
        answer.appendChild(el("button","tv-smart-action","فتح القنوات")); answer.lastChild.addEventListener("click",function(){openView("channels");});
      } else {
        answer.textContent = "أستطيع إرشادك حالياً في إضافة M3U وXtream، مشاكل تشغيل القنوات، التحديث، ومركز المباريات. اكتب سؤالك بكلمات أوضح.";
      }
    }
    form.addEventListener("submit",function(event){event.preventDefault();clear(answer);respond(input.value);});
    main.appendChild(root);
  }

  function setupOnDemandView(){
    var form=document.getElementById("tv-vod-form"),list=document.getElementById("tv-vod-list"),status=document.getElementById("tv-vod-status"),load=document.getElementById("tv-vod-load");
    if(!form||!list||!status||!load)return;
    var catalog={movies:[],series:[]},filter="movie",loadedAt=0,credentials=null;
    function render(){clear(list);var items=filter==="series"?catalog.series:catalog.movies;if(filter==="cartoon")items=catalog.movies.filter(function(x){return /cartoon|animation|kids|children|كرتون|أطفال|رسوم/i.test((x.name||"")+" "+(x.category||""));});if(!items.length){list.appendChild(el("p","tv-match-empty","لا توجد عناصر في هذا التصنيف ضمن اشتراكك."));return;}items.forEach(function(item){var card=el("article","tv-vod-card","");if(item.logo&&/^https:\/\//i.test(item.logo)){var img=el("img","tv-vod-poster","");img.src=item.logo;img.alt="";img.loading="lazy";card.appendChild(img);}card.appendChild(el("strong","",item.name||"محتوى"));card.appendChild(el("small","tv-muted",item.category||""));var play=el("button","tv-admin-button",filter==="series"?"عرض الحلقات":"▶ مشاهدة");play.type="button";play.addEventListener("click",function(){if(!credentials){status.textContent="أعد إدخال بيانات Xtream لتحميل رابط التشغيل.";return;}try{if(filter==="series"){var eps=JSON.parse(window.AndroidSupabase.loadPersonalXtreamSeriesInfo(credentials.server,credentials.user,credentials.pass,String(item.id)));if(!eps.ok)throw new Error(eps.error);clear(list);(eps.episodes||[]).forEach(function(ep){var row=el("article","tv-vod-card","");row.appendChild(el("strong","",ep.name||"حلقة"));var btn=el("button","tv-admin-button","▶ تشغيل");btn.type="button";btn.addEventListener("click",function(){var r=JSON.parse(window.AndroidSupabase.openStreams(JSON.stringify([ep.url])));status.textContent=r.ok?"جارٍ تشغيل الحلقة.":(r.error||"تعذر التشغيل.");});row.appendChild(btn);list.appendChild(row);});status.textContent="تم تحميل "+(eps.episodes||[]).length+" حلقة.";}else{var r=JSON.parse(window.AndroidSupabase.buildPersonalXtreamVodUrl(credentials.server,credentials.user,credentials.pass,String(item.id),item.extension||"mp4","movie"));if(!r.ok)throw new Error(r.error);var opened=JSON.parse(window.AndroidSupabase.openStreams(JSON.stringify([r.url])));status.textContent=opened.ok?"جارٍ تشغيل الفيلم.":(opened.error||"تعذر التشغيل.");}}catch(e){status.textContent=e.message||"تعذر تشغيل المحتوى.";}});card.appendChild(play);list.appendChild(card);});}
    function refresh(force){if(!force&&loadedAt&&Date.now()-loadedAt<86400000){status.textContent="القائمة حديثة؛ آخر تحديث خلال 24 ساعة.";return;}if(!credentials){status.textContent="أدخل بيانات Xtream لتحميل المحتوى.";return;}load.disabled=true;status.textContent="جارٍ تحديث القائمة...";try{var d=JSON.parse(window.AndroidSupabase.loadPersonalXtreamVod(credentials.server,credentials.user,credentials.pass));if(!d.ok)throw new Error(d.error);catalog.movies=d.movies||[];catalog.series=d.series||[];loadedAt=Date.now();render();status.textContent="تم تحديث القائمة: "+catalog.movies.length+" فيلم و"+catalog.series.length+" مسلسل. التحديث التالي بعد 24 ساعة.";}catch(e){status.textContent=e.message||"تعذر تحميل القائمة.";}load.disabled=false;}
    form.addEventListener("submit",function(e){e.preventDefault();credentials={server:document.getElementById("tv-vod-server").value.trim().replace(/\/$/,""),user:document.getElementById("tv-vod-user").value.trim(),pass:document.getElementById("tv-vod-pass").value};refresh(true);});
    var refreshButton=document.getElementById("tv-vod-refresh");if(refreshButton)refreshButton.addEventListener("click",function(){refresh(true);});
    document.querySelectorAll("[data-vod-filter]").forEach(function(button){button.addEventListener("click",function(){filter=button.getAttribute("data-vod-filter");document.querySelectorAll("[data-vod-filter]").forEach(function(x){x.setAttribute("aria-pressed",String(x===button));});render();});});
    window.NAKAA_TV_VOD={refreshIfNeeded:function(){if(loadedAt&&Date.now()-loadedAt<86400000)return;if(credentials){refresh(false);return;}status.textContent="أدخل بيانات مزوّد Xtream للتحديث؛ كلمة المرور لا تُحفظ.";},refresh:function(){refresh(true);}};
  }
  function setupMainNavigation(main) {
    if (!main || document.getElementById("tv-main-navigation")) return;
    var nav=el("nav","tv-main-navigation",""); nav.id="tv-main-navigation";
    var entry=document.getElementById("tv-entry-view");
    var views=[["home","الرئيسية","tv-home-view"],["channels","بث مباشر","tv-channels-view"],["vod","بث مسجل","tv-vod-view"],["matches","نتائج المباريات","tv-matches-view"],["assistant","المساعد الذكي","tv-smart-assistant-view"],["plans","الاشتراك","tv-plans-view"],["account","حسابي","tv-account"],["admin","الإدارة","tv-admin-view"]];
    function show(name){
      if(entry) entry.hidden=name!=="entry"; nav.hidden=name==="entry";
      views.forEach(function(item){var view=document.getElementById(item[2]);if(view)view.hidden=item[0]!==name;var button=nav.querySelector('[data-main-view="'+item[0]+'"]');if(button)button.setAttribute("aria-current",item[0]===name?"page":"false");});
      if(name==="admin"&&!isAdminSession()){show("home");return;}
      if(name==="account"){openAccountTab(hasVerifiedSession()?"profile":"login");if(hasVerifiedSession())refreshSessionAndCatalog();}
      if(name==="matches"&&window.NAKAA_TV_MATCHES)window.NAKAA_TV_MATCHES.refresh();
      if(name==="vod"&&window.NAKAA_TV_VOD)window.NAKAA_TV_VOD.refreshIfNeeded();
      window.scrollTo(0,0);
    }
    views.forEach(function(item){var button=el("button","tv-main-nav-button",item[1]);button.type="button";button.setAttribute("data-main-view",item[0]);button.addEventListener("click",function(){show(item[0]);});if(item[0]==="admin"&&!isAdminSession())button.hidden=true;nav.appendChild(button);});
    main.insertBefore(nav,main.firstChild);
    document.querySelectorAll("[data-open-main-view]").forEach(function(button){button.addEventListener("click",function(){show(button.getAttribute("data-open-main-view"));});});
    document.querySelectorAll("[data-entry-action]").forEach(function(button){button.addEventListener("click",function(){var action=button.getAttribute("data-entry-action");if(action==="guest"){show("home");}else if(action==="plans"){show("plans");}else{show("account");openAccountTab(action==="signup"?"signup":"login");}});});
    window.NAKAA_TV_NAV={show:show}; show("entry");
  }

  function renderAdmin(data) {
    if (!isAdminSession()) return;
    var customerList=document.getElementById("tv-admin-customers");
    var subList=document.getElementById("tv-admin-subscriptions");
    var payList=document.getElementById("tv-admin-payments");
    if(!subList || !payList || !customerList) return;
    clear(customerList); clear(subList); clear(payList);
    var customers=Array.isArray(data.customers)?data.customers:[];
    var registeredCount=document.getElementById("tv-admin-registered-count");
    var onlineCount=document.getElementById("tv-admin-online-count");
    if(registeredCount) registeredCount.textContent="إجمالي الحسابات المسجلة: "+customers.length;
    if(onlineCount) onlineCount.textContent="المتصلون الآن: غير متاح — يلزم تفعيل خدمة الحضور المباشر الآمنة";
    if(!customers.length) customerList.appendChild(el("p","tv-profile-row","لا توجد حسابات زبائن مسجلة بعد."));
    customers.forEach(function(customer){
      var row=el("article","tv-profile-row","");
      row.appendChild(el("strong","","الاسم: "+(customer.display_name||"الاسم غير مسجل")));
      row.appendChild(el("p","","الهاتف: "+(customer.phone||"غير مسجل")));
      row.appendChild(el("p","","معرّف الحساب: "+(customer.user_id||"—")));
      customerList.appendChild(row);
    });
    var subscriptions=Array.isArray(data.subscriptions)?data.subscriptions:[];
    if(!subscriptions.length) subList.appendChild(el("p","tv-profile-row","لا توجد اشتراكات."));
    subscriptions.forEach(function(sub){
      var row=el("article","tv-profile-row","");
      row.appendChild(el("strong","","الزبون: "+(sub.display_name||"الاسم غير مسجل")));
      if(sub.phone) row.appendChild(el("p","","الهاتف: "+sub.phone));
      row.appendChild(el("p","","الخطة: "+(sub.plan_code||"—")+" — "+(sub.status||"—")));
      row.appendChild(el("p","","معرّف الحساب: "+(sub.user_id||"—")));
      row.appendChild(el("p","","المعرّف: "+(sub.id||"—")));
      row.appendChild(el("p","","البداية: "+(sub.starts_at||"غير محددة")+" | النهاية: "+(sub.ends_at||"غير محددة")));
      if(sub.status==="pending" || sub.status==="active") {
        var activate=el("button","tv-admin-button",sub.status==="active"?"تمديد 30 يوماً":"تفعيل 30 يوماً");
        activate.type="button"; activate.addEventListener("click",function(){adminSubscriptionAction(sub.id,"activate",30);});
        row.appendChild(activate);
      }
      if(sub.status==="pending") {
        var reject=el("button","tv-admin-button tv-admin-danger","رفض الطلب"); reject.type="button";
        reject.addEventListener("click",function(){adminSubscriptionAction(sub.id,"reject",0);}); row.appendChild(reject);
      }
      subList.appendChild(row);
    });
    var payments=Array.isArray(data.payments)?data.payments:[];
    if(!payments.length) payList.appendChild(el("p","tv-profile-row","لا توجد طلبات دفع."));
    payments.forEach(function(payment){
      var row=el("article","tv-profile-row","");
      row.appendChild(el("strong","","دفع "+String(payment.amount_dzd||0)+" دج — "+(payment.status||"—")));
      row.appendChild(el("p","","الزبون: "+(payment.display_name||"الاسم غير مسجل")+(payment.phone?" | الهاتف: "+payment.phone:"")));
      row.appendChild(el("p","","حساب: "+(payment.user_id||"—")+" | الطريقة: "+(payment.method||"—")));
      row.appendChild(el("p","","المرجع: "+(payment.reference||"—")+" | الاشتراك: "+(payment.subscription_id||"—")));
      if(payment.status==="pending") {
        var confirm=el("button","tv-admin-button","تأكيد الدفع"); confirm.type="button";
        confirm.addEventListener("click",function(){adminPaymentAction(payment.id,"confirm");});
        var reject=el("button","tv-admin-button tv-admin-danger","رفض الدفع"); reject.type="button";
        reject.addEventListener("click",function(){adminPaymentAction(payment.id,"reject");});
        row.appendChild(confirm); row.appendChild(reject);
      }
      payList.appendChild(row);
    });
  }

  function adminSubscriptionAction(id, action, days) {
    if(!isAdminSession()) return;
    try {
      var result=JSON.parse(window.AndroidSupabase.adminReviewSubscription(id,action,days));
      if(!result.ok) { alert(result.error||"تعذر تحديث الاشتراك."); return; }
      refreshSessionAndCatalog();
    } catch(error) { alert("تعذر الاتصال بالخدمة."); }
  }

  function adminPaymentAction(id, action) {
    if(!isAdminSession()) return;
    try {
      var result=JSON.parse(window.AndroidSupabase.adminReviewPayment(id,action));
      if(!result.ok) { alert(result.error||"تعذر تحديث الدفع."); return; }
      refreshSessionAndCatalog();
    } catch(error) { alert("تعذر الاتصال بالخدمة."); }
  }

  function activeRows(rows, field) {
    return rows
      .filter(function (row) {
        return row && row.active === true;
      })
      .sort(function (left, right) {
        var a = left[field];
        var b = right[field];
        if (typeof a === "number" && typeof b === "number") return a - b;
        return String(a || "").localeCompare(String(b || ""));
      });
  }

  function nameOf(row) {
    return row.name_ar || row.name_fr || "";
  }

  function hasVerifiedSession() {
    if (typeof window.AndroidSupabase !== "object") return false;
    try {
      var status = JSON.parse(
        window.AndroidSupabase.getStatus(),
      );
      return status.configured === true &&
        status.authenticated === true;
    } catch (error) {
      return false;
    }
  }

  function renderLogo(channel) {
    var placeholder = el("span", "tv-logo-placeholder", "📺");
    if (!hasVerifiedSession()) return placeholder;
    if (
      typeof channel.logo_url !== "string" ||
      !/^https:\/\//i.test(channel.logo_url)
    ) {
      return placeholder;
    }

    var logo = el("img", "tv-dynamic-logo", "");
    logo.src = channel.logo_url;
    logo.alt = nameOf(channel);
    logo.addEventListener("error", function () {
      if (logo.parentNode) logo.parentNode.removeChild(logo);
    });
    return logo;
  }

  function updateAccountStatus() {
    var authenticated = hasVerifiedSession();
    var loginTitle = document.getElementById("tv-login-title");
    var signupTitle = document.getElementById("tv-signup-title");
    if (loginTitle) loginTitle.textContent = authenticated ? "حالة الحساب: متصل" : "تسجيل الدخول";
    if (signupTitle) signupTitle.textContent = authenticated ? "تم الاتصال بالحساب" : "إنشاء حساب";
    var adminButton = document.querySelector('[data-main-view="admin"]');
    if (adminButton) adminButton.hidden = !isAdminSession();
  }

  function openAccountTab(name) {
    var root = document.getElementById("tv-account");
    if (!root) return;
    var tab = root.querySelector('[data-tab="' + name + '"]');
    if (tab) tab.click();
    root.scrollIntoView({ behavior: "smooth", block: "start" });
  }

  function planActionStatus(message) {
    var plansView = document.querySelector(".plans");
    if (!plansView) return null;
    var status = document.getElementById("tv-plan-action-status");
    if (!status) {
      status = el("p", "tv-plan-action-status", "");
      status.id = "tv-plan-action-status";
      plansView.parentNode.insertBefore(status, plansView.nextSibling);
    }
    status.textContent = message || "";
    return status;
  }

  function attachPaymentForm(card, subscriptionId) {
    var form = el("form", "tv-payment-form", "");
    form.appendChild(el("p", "tv-muted",
      "اختر طريقة الدفع. لا يتم خصم أي مبلغ آلياً؛ الطلب يُرسل للإدارة للمراجعة والتأكيد."));
    var methodLabel = el("label", "tv-field", "طريقة الدفع");
    var method = document.createElement("select");
    [
      ["baridimob", "بريدي موب"],
      ["ccp", "تحويل CCP"],
      ["cash", "الدفع نقداً"],
      ["other", "طريقة أخرى"]
    ].forEach(function (item) {
      var option = document.createElement("option");
      option.value = item[0];
      option.textContent = item[1];
      method.appendChild(option);
    });
    methodLabel.appendChild(method);
    form.appendChild(methodLabel);

    var referenceLabel = el("label", "tv-field", "رقم العملية / المرجع (مطلوب لبريدي موب وCCP)");
    var reference = document.createElement("input");
    reference.type = "text";
    reference.name = "reference";
    reference.placeholder = "أدخل رقم العملية بعد التحويل";
    referenceLabel.appendChild(reference);
    form.appendChild(referenceLabel);

    var message = el("p", "tv-payment-status", "");
    message.setAttribute("aria-live", "polite");
    form.appendChild(message);
    var submit = el("button", "tv-submit-payment", "إرسال طلب الدفع");
    submit.type = "submit";
    form.appendChild(submit);

    method.addEventListener("change", function () {
      reference.required = method.value === "baridimob" || method.value === "ccp";
    });
    reference.required = true;

    form.addEventListener("submit", function (event) {
      event.preventDefault();
      if (!hasVerifiedSession() || typeof window.AndroidSupabase !== "object") {
        message.textContent = "انتهت جلسة الدخول. سجّل الدخول ثم أعد المحاولة.";
        openAccountTab("login");
        return;
      }
      submit.disabled = true;
      message.textContent = "جارٍ إرسال طلب الدفع...";
      try {
        var result = JSON.parse(window.AndroidSupabase.submitPayment(
          subscriptionId, method.value, reference.value.trim()
        ));
        if (!result.ok) {
          message.textContent = result.error || "تعذر إرسال طلب الدفع.";
          submit.disabled = false;
          return;
        }
        message.textContent = "تم تسجيل طلب الدفع. يبقى الاشتراك معلّقاً حتى تأكيد الإدارة.";
        submit.textContent = "تم إرسال الطلب";
        refreshSessionAndCatalog();
        openAccountTab("subscriptions");
      } catch (error) {
        message.textContent = "تعذر الاتصال. حاول مرة أخرى.";
        submit.disabled = false;
      }
    });
    card.appendChild(form);
  }

  function requestPlan(plan, card, button) {
    if (!hasVerifiedSession()) {
      planActionStatus("للاشتراك، سجّل الدخول أو أنشئ حساباً أولاً.");
      openAccountTab("login");
      return;
    }
    if (typeof window.AndroidSupabase !== "object" ||
        typeof window.AndroidSupabase.requestSubscription !== "function") {
      planActionStatus("وظيفة الاشتراك غير متاحة في هذه النسخة. حدّث التطبيق.");
      return;
    }
    button.disabled = true;
    button.textContent = "جارٍ إرسال الطلب...";
    try {
      var result = JSON.parse(window.AndroidSupabase.requestSubscription(plan.code));
      if (!result.ok) {
        planActionStatus(result.error || "تعذر إنشاء طلب الاشتراك.");
        button.disabled = false;
        button.textContent = plan.code === "free" ? "طلب الخطة المجانية" : "اشترك الآن";
        return;
      }
      if (Number(result.amount_dzd) === 0) {
        button.textContent = "تم إرسال طلب التفعيل";
        planActionStatus("تم إرسال طلب الخطة المجانية، وهو بانتظار موافقة الإدارة.");
        refreshSessionAndCatalog();
        openAccountTab("subscriptions");
        return;
      }
      button.textContent = "تم إنشاء الطلب";
      planActionStatus("تم إنشاء طلب الاشتراك. أكمل بيانات الدفع أدناه.");
      attachPaymentForm(card, result.subscription_id);
    } catch (error) {
      planActionStatus("تعذر الاتصال بالخدمة. تحقق من الإنترنت ثم أعد المحاولة.");
      button.disabled = false;
      button.textContent = plan.code === "free" ? "طلب الخطة المجانية" : "اشترك الآن";
    }
  }

  function featureLabels(features) {
    if (!features) return [];
    if (typeof features === "string") {
      try { features = JSON.parse(features); } catch (error) { return [features]; }
    }
    if (Array.isArray(features)) return features.map(String);
    if (typeof features !== "object") return [String(features)];
    var labels = [];
    if (features.quality === "standard") labels.push("جودة عادية");
    else if (features.quality === "up_to_4k") labels.push("جودة تصل إلى 4K");
    if (features.channels === "free") labels.push("القنوات المجانية");
    else if (features.channels === "licensed_premium") labels.push("قنوات مميزة مرخّصة عند توفرها");
    if (features.monthly === true) labels.push("اشتراك شهري");
    Object.keys(features).forEach(function (key) {
      if (["quality", "channels", "monthly"].indexOf(key) === -1) labels.push(key + ": " + String(features[key]));
    });
    return labels;
  }

  function classifyChannel(channel, categories) {
    var name = String(channel.name_ar || channel.name_fr || "").toLowerCase();
    var category = "";
    for (var i = 0; i < categories.length; i++) {
      if (categories[i].id === channel.category_id) {
        category = String(categories[i].name_ar || categories[i].name_fr || "").toLowerCase();
        break;
      }
    }
    var value = category + " " + name;
    if (/رياض|sport|bein|بي.?إن|كرة|football/.test(value)) return "sports";
    if (/أطفال|اطفال|طفل|kids|children|cartoon|animation|طيور الجنة|براعم|سبيستون/.test(value)) return "kids";
    if (/وثائق|document|discovery|nat geo|national geographic|history|animal planet/.test(value)) return "documentary";
    if (/أخبار|اخبار|news|الجزيرة|العربية|الحدث|فرانس 24|sky news|bbc news/.test(value)) return "news";
    if (/أجنبية|اجنبية|أجنبي|اجنبي|foreign|international|فرنسية|فرنسي|فرنسية|english|france|usa|uk|أوروبية|اوروبية/.test(value)) return "foreign";
    if (/عربية|العربية|arabic|عربي|الجزائر|جزائر|تونس|مصر|لبنان|المغرب|سوريا|السعودية|iraq|kuwait|oman|qatar/.test(value)) return "arabic";
    return "arabic";
  }

  function renderCatalog(data) {
    if (!data || !Array.isArray(data.categories) || !Array.isArray(data.channels) || !Array.isArray(data.plans)) {
      throw new TypeError("بيانات القنوات والخطط غير صالحة.");
    }
    var channelsView = document.querySelector(".channels");
    var plansView = document.querySelector(".plans");
    if (!channelsView || !plansView) throw new Error("أقسام القنوات والخطط غير موجودة.");
    var categories = activeRows(data.categories, "sort_order");
    var channels = activeRows(data.channels, "sort_order");
    var personalChannels = [];
    try { personalChannels = JSON.parse(localStorage.getItem("nakaa_tv_personal_m3u_v1") || "[]"); } catch (e) { personalChannels = []; }
    if (!Array.isArray(personalChannels)) personalChannels = [];
    personalChannels = personalChannels.filter(function(item) { return item && typeof item.url === "string" && /^https?:\/\//i.test(item.url); }).slice(0,300);
    personalChannels.forEach(function(item, index) {
      var categoryName = String(item.category || "قائمتي الخاصة").slice(0,80);
      var categoryId = "personal-m3u-" + categoryName.toLowerCase().replace(/[^a-z0-9\u0600-\u06ff]+/g,"-");
      if (!categories.some(function(c) { return c.id === categoryId; })) categories.push({id:categoryId,name_ar:categoryName,name_fr:categoryName,active:true,sort_order:9999});
      var id = "personal-m3u-" + index;
      channels.push({id:id,name_ar:String(item.name || "قناة").slice(0,120),name_fr:String(item.name || "قناة").slice(0,120),category_id:categoryId,description_ar:"من قائمة M3U الشخصية",logo_url:item.logo || "",is_free:true,active:true,sort_order:9999});
    });
    var publicChannels = [];
    try { publicChannels = JSON.parse(localStorage.getItem("nakaa_tv_public_m3u_v1") || "[]"); } catch (e) { publicChannels = []; }
    if (!Array.isArray(publicChannels)) publicChannels = [];
    publicChannels = publicChannels.filter(function(item) { return item && typeof item.url === "string" && /^https:\/\//i.test(item.url); }).slice(0,600);
    publicChannels.forEach(function(item, index) {
      var categoryName = String(item.category || "قنوات عامة").slice(0,80);
      var categoryId = "public-m3u-category-" + categoryName.toLowerCase().replace(/[^a-z0-9\u0600-\u06ff]+/g,"-");
      if (!categories.some(function(c) { return c.id === categoryId; })) categories.push({id:categoryId,name_ar:categoryName,name_fr:categoryName,active:true,sort_order:9998});
      var id = "public-m3u-" + index;
      channels.push({id:id,name_ar:String(item.name || "قناة").slice(0,120),name_fr:String(item.name || "قناة").slice(0,120),category_id:categoryId,description_ar:"من القوائم العامة العربية والفرنسية والرياضية",logo_url:item.logo || "",is_free:true,active:true,sort_order:9998});
    });
    var plans = activeRows(data.plans, "code");
    var sourcesRestricted = data.sourcesRestricted === true;
    var sources = Array.isArray(data.sources) ? data.sources.filter(function (source) {
      return source && source.active === true && typeof source.stream_url === "string" && /^https?:\/\//i.test(source.stream_url);
    }) : [];
    // Only treat direct media files as playable. Official website pages are not live stream URLs.
    function isDirectMediaUrl(value) {
      try {
        var parsed = new URL(value);
        if (parsed.protocol !== "https:" && parsed.protocol !== "http:") return false;
        var path = parsed.pathname.toLowerCase();
        var hint = ((parsed.searchParams.get("format") || "") + " " +
          (parsed.searchParams.get("type") || "") + " " +
          (parsed.searchParams.get("mime") || "")).toLowerCase();
        return /\.(m3u8|mpd|mp4|webm)$/i.test(path) ||
          hint.includes("m3u8") || hint.includes("mpegurl") || hint.includes("hls") ||
          hint.includes("dash") || hint.includes("mp4") || hint.includes("webm") ||
          hint.includes("video/");
      } catch (_) {
        return false;
      }
    }
    var sourceByChannel = {};
    function qualityRank(source) {
      var q = String(source.quality || "").toLowerCase().replace(/\s+/g, "");
      if (/4k|2160|uhd/.test(q)) return 0;
      if (/1080|fullhd|fhd/.test(q)) return 1;
      if (/720|hd/.test(q)) return 2;
      if (/480|sd/.test(q)) return 3;
      return 4;
    }
    personalChannels.forEach(function(item,index) { sources.push({channel_id:"personal-m3u-"+index,stream_url:item.url,source_name:"قائمة M3U",quality:item.quality || "auto",active:true}); });
    publicChannels.forEach(function(item,index) { sources.push({channel_id:"public-m3u-"+index,stream_url:item.url,source_name:"قائمة عامة",quality:item.quality || "auto",active:true}); });
    sources.forEach(function (source) {
      // The native bridge independently checks the official-host allowlist.
      if (!sourceByChannel[source.channel_id]) sourceByChannel[source.channel_id] = [];
      sourceByChannel[source.channel_id].push(source);
    });
    Object.keys(sourceByChannel).forEach(function (channelId) {
      sourceByChannel[channelId].sort(function (left, right) {
        var rank = qualityRank(left) - qualityRank(right);
        return rank !== 0 ? rank : String(left.source_name || "").localeCompare(String(right.source_name || ""));
      });
    });
    function playButtonLabel(source) {
      if (!source) return "لا يوجد مصدر رسمي متاح";
      if (isDirectMediaUrl(source.stream_url)) return "▶ تشغيل البث المباشر";
      try {
        var host = new URL(source.stream_url).hostname.toLowerCase();
        if (host === "bein.net" || host.endsWith(".bein.net") || host === "bein.com" || host.endsWith(".bein.com")) return "فتح تطبيق beIN CONNECT الرسمي";
      } catch (_) {}
      return "▶ فتح مشغّل القناة الرسمي";
    }

    function isOfficialPageUrl(value) {
      try {
        var host = new URL(value).hostname.toLowerCase();
        return ["aljazeera.com","euronews.com","nhk.or.jp","bein.com","bein.net","entv.dz","ennaharonline.com","echoroukonline.com","player.dzsecurity.net","youtube.com","youtube-nocookie.com","shahid.mbc.net"].some(function (domain) {
          return host === domain || host.endsWith("." + domain);
        });
      } catch (_) { return false; }
    }

    var tools = document.getElementById("tv-catalog-tools");
    if (!tools) {
      tools = el("section", "tv-catalog-tools", "");
      tools.id = "tv-catalog-tools";
      channelsView.parentNode.insertBefore(tools, channelsView);
    }
    clear(tools);
    var searchLabel = el("label", "tv-search-label", "ابحث عن قناة");
    var search = document.createElement("input");
    search.type = "search";
    search.id = "tv-channel-search";
    search.placeholder = "اسم القناة أو البلد أو التصنيف...";
    search.setAttribute("aria-label", "البحث عن قناة");
    searchLabel.appendChild(search);
    tools.appendChild(searchLabel);

    var filter = document.getElementById("tv-channel-filters");
    if (!filter) {
      filter = el("nav", "tv-channel-filters", "");
      filter.id = "tv-channel-filters";
      tools.appendChild(filter);
    } else {
      tools.appendChild(filter);
    }
    clear(filter);

    var status = document.getElementById("tv-channel-status");
    if (!status) {
      status = el("p", "tv-channel-status", "");
      status.id = "tv-channel-status";
      tools.appendChild(status);
    } else {
      tools.appendChild(status);
    }
    var count = el("p", "tv-catalog-count", "");
    count.id = "tv-catalog-count";
    tools.appendChild(count);

    var selected = { type: "all", value: "all" };
    var favoritesOnly = false;
    var favoriteKey = "nakaa_tv_favorites_v1";
    function readFavorites() {
      try {
        var value = JSON.parse(localStorage.getItem(favoriteKey) || "[]");
        return Array.isArray(value) ? value : [];
      } catch (error) { return []; }
    }
    var favorites = readFavorites();
    function saveFavorites() {
      try { localStorage.setItem(favoriteKey, JSON.stringify(favorites)); } catch (error) {}
    }

    var quickFilters = [
      { type: "all", value: "all", label: "🌐 كل القنوات" },
      { type: "group", value: "sports", label: "⚽ قنوات رياضية" },
      { type: "group", value: "arabic", label: "🌙 قنوات عربية" },
      { type: "group", value: "kids", label: "🧸 قنوات أطفال" },
      { type: "group", value: "documentary", label: "🌍 قنوات وثائقية" },
      { type: "group", value: "foreign", label: "🎬 قنوات أجنبية" },
      { type: "group", value: "news", label: "📰 قنوات إخبارية" },
      { type: "favorites", value: "favorites", label: "⭐ المفضلة" }
    ];
    quickFilters.forEach(function (item) {
      var button = el("button", "tv-filter-button tv-category-button", item.label);
      button.type = "button";
      button.setAttribute("aria-pressed", "false");
      button.addEventListener("click", function () {
        selected = { type: item.type, value: item.value };
        favoritesOnly = item.type === "favorites";
        status.textContent = "";
        draw();
      });
      filter.appendChild(button);
    });

    var refresh = el("button", "tv-refresh-button", "↻ تحديث القنوات");
    refresh.type = "button";
    refresh.addEventListener("click", function () {
      if (refresh.disabled) return;
      refresh.disabled = true;
      refresh.textContent = "⏳ جارٍ تحديث القنوات...";
      status.textContent = "جارٍ الاتصال بقاعدة البيانات وتحديث القنوات...";
      try {
        if (typeof window.AndroidSupabase !== "object" ||
            typeof window.AndroidSupabase.getCatalog !== "function") {
          throw new Error("خدمة القنوات غير متاحة في هذه النسخة.");
        }
        var updated = refreshSessionAndCatalog();
        if (updated === false) throw new Error("تعذر جلب قائمة القنوات.");
        status.textContent = "اكتمل تحديث القنوات.";
      } catch (error) {
        status.textContent = error && error.message
          ? error.message : "تعذر تحديث القنوات. تحقق من الإنترنت وحاول مجدداً.";
      } finally {
        refresh.disabled = false;
        refresh.textContent = "↻ تحديث القنوات";
      }
    });
    tools.appendChild(refresh);

    function draw() {
      clear(channelsView);
      var query = String(search.value || "").trim().toLowerCase();
      var rows = channels.filter(function (channel) {
        var category = categories.filter(function (item) { return item.id === channel.category_id; })[0] || {};
        var group = classifyChannel(channel, categories);
        var matches = selected.type === "all" ||
          (selected.type === "group" && (group === selected.value || (selected.value === "sports" && group === "bein"))) ||
          (selected.type === "category" && channel.category_id === selected.value) ||
          (selected.type === "favorites" && favorites.indexOf(channel.id) !== -1);
        if (favoritesOnly && favorites.indexOf(channel.id) === -1) matches = false;
        var haystack = [channel.name_ar, channel.name_fr, channel.description_ar, category.name_ar, category.name_fr].join(" ").toLowerCase();
        return matches && (!query || haystack.indexOf(query) !== -1);
      });
      count.textContent = "عدد القنوات: " + rows.length + " من " + channels.length +
        " • مصادر رسمية مسجلة: " + sources.length;
      Array.prototype.forEach.call(filter.children, function (button) {
        var label = button.textContent || "";
        var isActive = false;
        if (button.classList.contains("tv-category-button")) {
          var selectedCategory = categories.filter(function (item) { return item.id === selected.value; })[0];
          isActive = selected.type === "category" && !!selectedCategory &&
            button.textContent === "📂 " + (selectedCategory.name_ar || selectedCategory.name_fr || "تصنيف");
        } else {
          var index = quickFilters.findIndex(function (item) { return item.label === label; });
          if (index >= 0) isActive = quickFilters[index].type === selected.type && quickFilters[index].value === selected.value;
        }
        button.setAttribute("aria-pressed", String(isActive));
      });
      if (!rows.length) {
        channelsView.appendChild(el("p", "card tv-empty", query ? "لا توجد نتائج مطابقة للبحث." : "لا توجد قنوات في هذا القسم حالياً."));
        return;
      }
      rows.forEach(function (channel) {
        var card = el("article", "card tv-channel-card", "");
        var channelSources = sourceByChannel[channel.id] || [];
        card.appendChild(renderLogo(channel));
        card.appendChild(el("h3", "", nameOf(channel) || "قناة"));
        var category = categories.filter(function (item) { return item.id === channel.category_id; })[0];
        if (category) card.appendChild(el("p", "tv-muted", category.name_ar || category.name_fr || ""));
        if (channel.description_ar) card.appendChild(el("p", "", channel.description_ar));
        var directSources = channelSources.filter(function (source) { return isDirectMediaUrl(source.stream_url); });
        var pageSources = channelSources.filter(function (source) { return !isDirectMediaUrl(source.stream_url) && isOfficialPageUrl(source.stream_url); });
        card.appendChild(el("p", "tv-source-state", directSources.length ? "● رابط فيديو مباشر" : pageSources.length ? "● مصدر البث الرسمي — مشغّل القناة فقط" : "○ لا يوجد مصدر رسمي مسجل"));
        if (channel.is_free) card.appendChild(el("p", "tv-muted", "متاحة مجاناً"));
        var actions = el("div", "tv-channel-actions", "");
        var favorite = el("button", "tv-favorite-button", favorites.indexOf(channel.id) !== -1 ? "★ محفوظة" : "☆ أضف للمفضلة");
        favorite.type = "button";
        favorite.setAttribute("aria-pressed", String(favorites.indexOf(channel.id) !== -1));
        favorite.addEventListener("click", function () {
          var at = favorites.indexOf(channel.id);
          if (at === -1) favorites.push(channel.id);
          else favorites.splice(at, 1);
          saveFavorites();
          favorite.textContent = at === -1 ? "★ محفوظة" : "☆ أضف للمفضلة";
          favorite.setAttribute("aria-pressed", String(at === -1));
          if (favoritesOnly && at !== -1) draw();
        });
        actions.appendChild(favorite);
        var playableSources = directSources.concat(pageSources);
        var selectedSource = playableSources[0] || null;
        if (playableSources.length > 1) {
          var sourceLabel = el("label", "tv-source-label", "اختر مصدر المشاهدة");
          var sourceSelect = document.createElement("select");
          sourceSelect.className = "tv-source-select";
          sourceSelect.setAttribute("aria-label", "اختر مصدر المشاهدة");
          playableSources.forEach(function (source, index) {
            var option = document.createElement("option");
            option.value = String(index);
            option.textContent = source.source_name || ("المصدر " + (index + 1));
            sourceSelect.appendChild(option);
          });
          sourceSelect.addEventListener("change", function () {
            selectedSource = playableSources[Number(sourceSelect.value)] || null;
            play.disabled = !selectedSource;
            play.textContent = playButtonLabel(selectedSource);
          });
          actions.appendChild(sourceLabel);
          actions.appendChild(sourceSelect);
        }
        var play = el("button", "tv-play-button", playButtonLabel(selectedSource));
        play.type = "button";
        play.disabled = !selectedSource;
        play.addEventListener("click", function () {
          if (!selectedSource) return;
          var result;
          try {
            if (isDirectMediaUrl(selectedSource.stream_url)) {
              var directBackupSources = playableSources.filter(function (item) {
                return isDirectMediaUrl(item.stream_url);
              });
              directBackupSources.sort(function (left, right) {
                if (left === selectedSource) return -1;
                if (right === selectedSource) return 1;
                return qualityRank(left) - qualityRank(right);
              });
              var backupUrls = directBackupSources.map(function (item) { return item.stream_url; });
              result = JSON.parse(window.AndroidSupabase.openStreams(JSON.stringify(backupUrls)));
            } else {
              result = JSON.parse(window.AndroidSupabase.openStream(selectedSource.stream_url));
            }
            status.textContent = result.ok
              ? (result.state === "native_player_opened" ? "بدأ تشغيل البث؛ إذا تعطل المصدر سينتقل المشغّل تلقائياً إلى المصدر الاحتياطي التالي." : result.state === "bein_official_app_opened" ? "تم فتح تطبيق beIN CONNECT الرسمي. اختر القناة المجانية أو سجّل الدخول للاشتراك في القنوات الأخرى."
                : result.state === "bein_official_web_fallback" ? "لم يُعثر على تطبيق beIN CONNECT؛ تم فتح الموقع الرسمي في المتصفح."
                : isDirectMediaUrl(selectedSource.stream_url) ? "تم فتح مشغّل الفيديو." : "تم فتح مصدر القناة الرسمي.")
              : (result.error || "تعذر فتح المصدر الرسمي.");
          } catch (error) {
            status.textContent = "تعذر فتح المصدر الرسمي على هذا الجهاز حالياً.";
          }
        });
        actions.appendChild(play);
        card.appendChild(actions);
        channelsView.appendChild(card);
      });
    }
    search.addEventListener("input", draw);
    draw();

    var planCards = [];
    plans.forEach(function (plan) {
      var card = el("article", "card", "");
      card.appendChild(el("h3", "", plan.name_ar || plan.code || "خطة"));
      var amount = Number(plan.monthly_price_dzd);
      var price = !isFinite(amount) ? "السعر غير محدد" : amount === 0 ? "مجانية" : String(amount) + " دج / شهر";
      card.appendChild(el("div", "price", price));
      featureLabels(plan.features).forEach(function (feature) { card.appendChild(el("p", "tv-dynamic-features", feature)); });
      var subscribe = el("button", "tv-subscribe-button",
        plan.code === "free" ? "طلب الخطة المجانية" : "اشترك الآن");
      subscribe.type = "button";
      subscribe.addEventListener("click", function () {
        requestPlan(plan, card, subscribe);
      });
      card.appendChild(subscribe);
      planCards.push(card);
    });
    if (!planCards.length) planCards.push(el("p", "card", "لا توجد خطط نشطة حالياً."));
    clear(plansView);
    planCards.forEach(function (card) { plansView.appendChild(card); });
  }

  function renderAccount(data) {
    if (!data || !Array.isArray(data.subscriptions)) {
      throw new TypeError("بيانات الحساب غير صالحة.");
    }
    var profileName = document.getElementById("tv-profile-name");
    var profilePhone = document.getElementById("tv-profile-phone");
    var subscriptionList = document.getElementById("tv-subscription-list");
    var paymentList = document.getElementById("tv-payment-list");
    var historyList = document.getElementById("tv-watch-history-list");
    if (!profileName || !profilePhone || !subscriptionList || !paymentList || !historyList) {
      throw new Error("قسم الحساب غير مهيأ للعرض.");
    }

    var profile = data.profile || {};
    profileName.textContent = "الاسم الظاهر: " + (profile.display_name || "—");
    profilePhone.textContent = "رقم الهاتف: " + (profile.phone || "—");

    var subscriptionStates = {
      pending: "بانتظار المراجعة",
      active: "نشط",
      expired: "منتهي",
      cancelled: "ملغي",
      rejected: "مرفوض"
    };
    clear(subscriptionList);
    if (!data.subscriptions.length) {
      subscriptionList.appendChild(el("p", "tv-profile-row", "لا توجد اشتراكات لعرضها."));
    } else {
      data.subscriptions.forEach(function (subscription) {
        var row = el("div", "tv-profile-row", "");
        row.appendChild(el("strong", "", subscription.plan_code === "pro" ? "الخطة الاحترافية" : subscription.plan_code === "free" ? "الخطة المجانية" : (subscription.plan_code || "الخطة")));
        row.appendChild(el("p", "", "الحالة: " + (subscriptionStates[subscription.status] || subscription.status || "—")));
        row.appendChild(el("p", "", "البداية: " + (subscription.starts_at || "لم تُحدد بعد")));
        row.appendChild(el("p", "", "النهاية: " + (subscription.ends_at || "لم تُحدد بعد")));
        subscriptionList.appendChild(row);
      });
    }

    var paymentStates = { pending: "بانتظار التأكيد", confirmed: "مؤكد", rejected: "مرفوض" };
    var paymentMethods = { baridimob: "بريدي موب", ccp: "تحويل CCP", cash: "نقداً", other: "طريقة أخرى" };
    var payments = Array.isArray(data.payments) ? data.payments : [];
    clear(paymentList);
    if (!payments.length) {
      paymentList.appendChild(el("p", "tv-profile-row", "لا توجد طلبات دفع بعد."));
    } else {
      payments.forEach(function (payment) {
        var row = el("div", "tv-profile-row", "");
        row.appendChild(el("strong", "", String(payment.amount_dzd || 0) + " دج"));
        row.appendChild(el("p", "", "الطريقة: " + (paymentMethods[payment.method] || payment.method || "—")));
        row.appendChild(el("p", "", "الحالة: " + (paymentStates[payment.status] || payment.status || "—")));
        if (payment.reference) row.appendChild(el("p", "", "المرجع: " + payment.reference));
        row.appendChild(el("p", "", "التاريخ: " + (payment.created_at || "—")));
        paymentList.appendChild(row);
      });
    }

    clear(historyList);
    var history = Array.isArray(data.history) ? data.history : [];
    if (!history.length) {
      historyList.appendChild(el("p", "tv-profile-row", "لا يوجد سجل مشاهدة بعد."));
    } else {
      history.forEach(function (item) {
        var channel = item.channel || {};
        var row = el("div", "tv-profile-row", "");
        row.appendChild(el("strong", "", channel.name_ar || channel.name_fr || "قناة"));
        row.appendChild(el("p", "", "التاريخ: " + (item.watched_at || "—")));
        var seconds = Number(item.duration_seconds || 0);
        row.appendChild(el("p", "", "مدة المشاهدة: " + Math.floor(seconds / 60) + " دقيقة"));
        historyList.appendChild(row);
      });
    }
  }

  function refreshSessionAndCatalog() {
    if (typeof window.AndroidSupabase !== "object" ||
        typeof window.AndroidSupabase.getCatalog !== "function") return false;
    updateAccountStatus();
    var catalogLoaded = false;

    // Public catalog reads are protected by Supabase RLS.
    // Anonymous visitors receive active rows only; admins may receive drafts.
    try {
      var catalog = JSON.parse(
        window.AndroidSupabase.getCatalog(),
      );
      if (catalog.ok) {
        try {
          if (typeof window.AndroidSupabase.loadPublicM3uCatalog === "function") {
            var publicResult = JSON.parse(window.AndroidSupabase.loadPublicM3uCatalog());
            if (publicResult.ok && Array.isArray(publicResult.channels)) {
              localStorage.setItem("nakaa_tv_public_m3u_v1", JSON.stringify(publicResult.channels));
            }
          }
        } catch (publicError) {
          // Keep the last locally cached public channels if a list host is unavailable.
        }
        renderCatalog(catalog);
        catalogLoaded = true;
      } else {
        var failedView = document.querySelector(".channels");
        if (failedView) {
          clear(failedView);
          failedView.appendChild(el("p", "card", catalog.error || "تعذر تحميل القنوات من قاعدة البيانات."));
        }
      }
    } catch (error) {
      var channelsView = document.querySelector(".channels");
      if (channelsView) {
        clear(channelsView);
        channelsView.appendChild(
          el("p", "card", "تعذر تحميل القنوات. تحقق من اتصال الإنترنت وإعدادات التطبيق."),
        );
      }
    }

    if (!hasVerifiedSession()) return catalogLoaded;

    try {
      var account = JSON.parse(window.AndroidSupabase.getAccount());
      if (account.ok) renderAccount(account);
    } catch (error) {
      // Catalog remains available if account data cannot be loaded.
    }
    if (isAdminSession()) {
      try {
        var adminData = JSON.parse(window.AndroidSupabase.getAdminData());
        if (adminData.ok) renderAdmin(adminData);
      } catch (error) {
        var adminSubs=document.getElementById("tv-admin-subscriptions");
        if(adminSubs) adminSubs.textContent="تعذر تحميل لوحة الإدارة. تحقق من صلاحيات المسؤول.";
      }
    }
    return catalogLoaded;
  }


  function setupMatchCenter() {
    var root = document.getElementById("tv-matches-view");
    var list = document.getElementById("tv-match-list");
    var status = document.getElementById("tv-match-status");
    var refresh = document.getElementById("tv-matches-refresh");
    var search = document.getElementById("tv-match-search");
    var details = document.getElementById("tv-match-details");
    var detailsBody = document.getElementById("tv-match-details-body");
    var activeFilter = "live";
    var activeSport = "football";
    var matches = [];
    var busy = false;
    var timer = null;
    function matchesEndpoint() { return "https://sportscore.com/api/widget/matches/?sport=" + activeSport + "&limit=50"; }
    function cacheKey() { return "nm_tv_match_cache_v2_" + activeSport; }
    function sportLabel() { return ({football:"كرة القدم",basketball:"كرة السلة",cricket:"الكريكيت",tennis:"التنس"})[activeSport] || "الرياضة"; }

    if (!root || !list) return;

    function safeText(value) {
      if (value === null || value === undefined || value === "") return "—";
      if (typeof value === "object") return value.name || value.title || value.short_name || value.display_name || "—";
      return String(value);
    }
    function teamName(value) {
      if (typeof value === "string") return value;
      if (!value || typeof value !== "object") return "فريق";
      return safeText(value.name || value.team_name || value.short_name || value.title);
    }
    function scoreText(match) {
      var score = match.score || match.result || {};
      if (typeof score === "string") return score;
      if (score && typeof score === "object") {
        var value = score.live || score.current || score.final || score.full_time || score.display ||
          (score.home !== undefined && score.away !== undefined ? score.home + " - " + score.away : "");
        if (value && typeof value === "object") value = value.home + " - " + value.away;
        if (value) return String(value).replace(":", " - ");
      }
      if (match.home_score !== undefined || match.away_score !== undefined) {
        return safeText(match.home_score) + " - " + safeText(match.away_score);
      }
      if (match.goals && typeof match.goals === "object") {
        return safeText(match.goals.home) + " - " + safeText(match.goals.away);
      }
      return "—";
    }
    function matchStatus(match) {
      var raw = String(match.status || match.state || match.status_short || match.status_long || "").toLowerCase();
      if (/live|in.play|playing|1st half|2nd half|half.time|extra.time|penalt|inprogress|in_progress|ht|1h|2h/.test(raw)) return "live";
      if (/finish|full.time|ft|ended|after.extra|aet|complete|completed/.test(raw)) return "finished";
      if (/postpon|cancel|suspend|abandon/.test(raw)) return "other";
      return "upcoming";
    }
    function statusLabel(match) {
      var kind = matchStatus(match);
      if (kind === "live") return safeText(match.status_detail || match.status_long || match.status || "مباشرة");
      if (kind === "finished") return "انتهت";
      if (kind === "other") return safeText(match.status || "مؤجلة");
      return "لم تبدأ";
    }
    function kickoff(match) {
      var raw = match.kickoff_utc || match.kickoff || match.date || match.start_time ||
        (match.fixture && match.fixture.date) || match.match_date || "";
      if (!raw) return "موعد غير متوفر";
      var date = new Date(raw);
      if (isNaN(date.getTime())) return String(raw);
      return new Intl.DateTimeFormat("ar-DZ", {
        timeZone: "Africa/Algiers", day: "2-digit", month: "short",
        hour: "2-digit", minute: "2-digit"
      }).format(date);
    }
    function leagueName(match) {
      return safeText(match.league || match.competition || match.tournament || match.competition_name || "بطولة");
    }
    function isLive(match) { return matchStatus(match) === "live"; }
    function isFinished(match) { return matchStatus(match) === "finished"; }

    function renderMatches() {
      clear(list);
      var query = search ? search.value.trim().toLocaleLowerCase() : "";
      var visible = matches.filter(function(match) {
        var live = isLive(match), finished = isFinished(match);
        if (activeFilter === "live" && !live) return false;
        if (activeFilter === "upcoming" && matchStatus(match) !== "upcoming") return false;
        if (activeFilter === "finished" && !finished) return false;
        var text = [teamName(match.home_team || match.home || match.homeTeam),
          teamName(match.away_team || match.away || match.awayTeam), leagueName(match),
          safeText(match.country)].join(" ").toLocaleLowerCase();
        return !query || text.indexOf(query) >= 0;
      });
      var liveCount = matches.filter(isLive).length;
      var liveNode = document.getElementById("tv-match-live-count");
      var totalNode = document.getElementById("tv-match-total-count");
      if (liveNode) liveNode.textContent = String(liveCount);
      if (totalNode) totalNode.textContent = String(visible.length);
      if (!visible.length) {
        var empty = el("article", "tv-match-empty", activeFilter === "live"
          ? "لا توجد مباريات مباشرة حالياً. ستظهر المباريات هنا تلقائياً عند انطلاقها."
          : "لا توجد مباريات مطابقة لهذا الاختيار حالياً.");
        list.appendChild(empty);
        return;
      }
      visible.forEach(function(match) {
        var card = el("article", "tv-match-card", "");
        var top = el("div", "tv-match-card-top", "");
        top.appendChild(el("span", "tv-match-league", leagueName(match)));
        var kind = matchStatus(match);
        top.appendChild(el("span", kind === "live" ? "tv-match-state tv-match-state-live" :
          kind === "finished" ? "tv-match-state tv-match-state-finished" : "tv-match-state", statusLabel(match)));
        card.appendChild(top);
        var teams = el("div", "tv-match-teams", "");
        var home = el("div", "tv-match-team", "");
        var homeLogo = match.home_logo || match.home_team_logo || (match.home_team && match.home_team.logo);
        if (typeof homeLogo === "string" && /^https:\/\//i.test(homeLogo)) {
          var hi = document.createElement("img"); hi.src = homeLogo; hi.alt = ""; hi.loading = "lazy"; home.appendChild(hi);
        }
        home.appendChild(el("strong", "", teamName(match.home_team || match.home || match.homeTeam)));
        var away = el("div", "tv-match-team", "");
        var awayLogo = match.away_logo || match.away_team_logo || (match.away_team && match.away_team.logo);
        if (typeof awayLogo === "string" && /^https:\/\//i.test(awayLogo)) {
          var ai = document.createElement("img"); ai.src = awayLogo; ai.alt = ""; ai.loading = "lazy"; away.appendChild(ai);
        }
        away.appendChild(el("strong", "", teamName(match.away_team || match.away || match.awayTeam)));
        var center = el("div", "tv-match-score", "");
        center.appendChild(el("strong", "", scoreText(match)));
        if (kind === "live") center.appendChild(el("small", "", safeText(
          (match.score && (match.score.live_period || match.score.live_detail)) ||
          match.elapsed || match.minute || match.clock || "مباشرة"
        )));
        else center.appendChild(el("small", "", kickoff(match)));
        teams.appendChild(home); teams.appendChild(center); teams.appendChild(away);
        card.appendChild(teams);
        var footer = el("div", "tv-match-card-footer", "");
        footer.appendChild(el("span", "", safeText(match.country || match.venue || match.stadium || "")));
        var more = el("button", "tv-match-more", "تفاصيل المباراة");
        more.type = "button";
        more.addEventListener("click", function() { loadMatchDetails(match); });
        footer.appendChild(more); card.appendChild(footer);
        list.appendChild(card);
      });
    }

    function extractMatches(payload) {
      if (Array.isArray(payload)) return payload;
      if (!payload || typeof payload !== "object") return [];
      if (Array.isArray(payload.matches)) return payload.matches;
      if (Array.isArray(payload.data)) return payload.data;
      if (payload.data && Array.isArray(payload.data.matches)) return payload.data.matches;
      if (payload.result && Array.isArray(payload.result.matches)) return payload.result.matches;
      return [];
    }
    function setStatus(message) { if (status) status.textContent = message || ""; }

    function algeriaDateKey() {
      var parts = new Intl.DateTimeFormat("en-GB", {
        timeZone: "Africa/Algiers", year: "numeric", month: "2-digit", day: "2-digit"
      }).formatToParts(new Date());
      var values = {};
      parts.forEach(function(part) { values[part.type] = part.value; });
      return values.year + "-" + values.month + "-" + values.day;
    }

    function mergeMatchLists(lists) {
      var result = [];
      var seen = {};
      lists.forEach(function(items) {
        items.forEach(function(match) {
          var id = match.id || match.match_id || match.fixture_id || match.slug;
          var home = teamName(match.home_team || match.home || match.homeTeam);
          var away = teamName(match.away_team || match.away || match.awayTeam);
          var date = match.kickoff_utc || match.kickoff || match.date || match.start_time || "";
          var key = String(id || (home + "|" + away + "|" + date));
          if (!seen[key]) { seen[key] = true; result.push(match); }
        });
      });
      result.sort(function(a, b) {
        var rank = function(m) {
          var kind = matchStatus(m);
          return kind === "live" ? 0 : kind === "upcoming" ? 1 : kind === "finished" ? 2 : 3;
        };
        return rank(a) - rank(b);
      });
      return result;
    }

    async function loadMatches(manual) {
      if (busy) return;
      busy = true;
      if (refresh) { refresh.disabled = true; refresh.textContent = "⏳ جارٍ التحديث"; }
      if (manual || !matches.length) setStatus("جارٍ جلب النتائج والمواعيد...");
      try {
        var fixturesUrl = "https://sportscore.com/api/v1/fixtures/?sport=" + activeSport + "&date=" +
          encodeURIComponent(algeriaDateKey()) + "&limit=50&src=n-m-tv";
        var responses = await Promise.allSettled([
          fetch(matchesEndpoint() + "&src=n-m-tv", { method: "GET", cache: "no-store" }),
          fetch(fixturesUrl, { method: "GET", cache: "no-store" })
        ]);
        var lists = [];
        var failures = 0;
        for (var i = 0; i < responses.length; i++) {
          var outcome = responses[i];
          if (outcome.status !== "fulfilled" || !outcome.value.ok) { failures++; continue; }
          try {
            var body = await outcome.value.json();
            lists.push(extractMatches(body));
          } catch (parseError) { failures++; }
        }
        if (failures === responses.length) throw new Error("تعذر الاتصال بمصدر النتائج");
        matches = mergeMatchLists(lists);
        try { localStorage.setItem(cacheKey(), JSON.stringify({ savedAt: Date.now(), sport: activeSport, matches: matches })); } catch (cacheError) {}
        renderMatches();
        var now = new Date();
        var stamp = new Intl.DateTimeFormat("ar-DZ", { timeZone: "Africa/Algiers", hour: "2-digit", minute: "2-digit" }).format(now);
        var updated = document.getElementById("tv-match-updated");
        if (updated) updated.textContent = stamp;
        setStatus(matches.length ? "تم تحديث "+sportLabel()+". التحديث التلقائي يعمل كل دقيقة." :
          "لا توجد مباريات مسجلة في "+sportLabel()+" لهذا اليوم حالياً.");
      } catch (error) {
        if (!matches.length) {
          try {
            var cached = JSON.parse(localStorage.getItem(cacheKey()) || "{}");
            if (Array.isArray(cached.matches)) matches = cached.matches;
          } catch (cacheError) {}
        }
        renderMatches();
        setStatus(matches.length
          ? "تعذر الاتصال الآن؛ نعرض آخر نتائج محفوظة. سنحاول التحديث تلقائياً."
          : "تعذر تحميل النتائج. تحقق من الإنترنت ثم اضغط «تحديث الآن».");
      } finally {
        busy = false;
        if (refresh) { refresh.disabled = false; refresh.textContent = "⟳ تحديث الآن"; }
      }
    }

    function appendDetailValue(parent, key, value, depth) {
      if (depth > 2 || value === null || value === undefined || /odds|bet|forecast|prediction|model_pick/i.test(key)) return;
      var labels = {
        venue:"الملعب", stadium:"الملعب", referee:"الحكم", round:"الدور", stage:"المرحلة",
        status:"الحالة", minute:"الدقيقة", elapsed:"الدقيقة", attendance:"الحضور",
        date:"التاريخ", kickoff:"موعد البداية", home_team:"الفريق الأول", away_team:"الفريق الثاني",
        events:"أحداث المباراة", lineups:"التشكيلة", statistics:"الإحصائيات", stats:"الإحصائيات",
        score:"النتيجة", goals:"الأهداف", cards:"البطاقات", substitutions:"التبديلات"
      };
      var label = labels[key] || key.replace(/_/g, " ");
      if (Array.isArray(value)) {
        if (!value.length) return;
        var group = el("section", "tv-match-detail-group", "");
        group.appendChild(el("h4", "", label));
        value.slice(0, 30).forEach(function(item) {
          if (item && typeof item === "object") {
            var line = el("p", "", "");
            var bits = [];
            ["minute","time","player","player_name","team","team_name","type","detail","name","event","description","result"].forEach(function(k) {
              if (item[k] !== undefined && item[k] !== null) bits.push(safeText(item[k]));
            });
            line.textContent = bits.join(" · ") || JSON.stringify(item).slice(0, 220);
            group.appendChild(line);
          } else group.appendChild(el("p", "", safeText(item)));
        });
        parent.appendChild(group);
      } else if (typeof value === "object") {
        var nested = el("section", "tv-match-detail-group", "");
        nested.appendChild(el("h4", "", label));
        Object.keys(value).forEach(function(k) { appendDetailValue(nested, k, value[k], depth + 1); });
        if (nested.children.length > 1) parent.appendChild(nested);
      } else {
        var row = el("p", "tv-match-detail-row", "");
        row.textContent = label + ": " + safeText(value);
        parent.appendChild(row);
      }
    }

    async function loadMatchDetails(match) {
      if (!details || !detailsBody) return;
      details.hidden = false;
      details.scrollIntoView({ behavior: "smooth", block: "start" });
      clear(detailsBody);
      detailsBody.appendChild(el("p", "tv-muted", "جارٍ تحميل تفاصيل المباراة..."));
      var title = teamName(match.home_team || match.home || match.homeTeam) + " × " +
        teamName(match.away_team || match.away || match.awayTeam);
      var titleNode = document.getElementById("tv-match-details-title");
      if (titleNode) titleNode.textContent = title;
      var id = match.id || match.match_id || match.fixture_id || match.slug;
      if (!id) { clear(detailsBody); detailsBody.appendChild(el("p", "", "لا يتوفر معرّف لتفاصيل هذه المباراة.")); return; }
      try {
        var response = await fetch("https://sportscore.com/api/widget/match/?sport=" + activeSport + "&id=" +
          encodeURIComponent(String(id)) + "&src=n-m-tv", { method: "GET", cache: "no-store" });
        if (!response.ok) throw new Error("HTTP " + response.status);
        var payload = await response.json();
        var data = payload.match || payload.data || payload;
        clear(detailsBody);
        appendDetailValue(detailsBody, "league", data.league || data.competition || leagueName(match), 0);
        appendDetailValue(detailsBody, "venue", data.venue || data.stadium || match.venue, 0);
        appendDetailValue(detailsBody, "status", data.status || match.status, 0);
        appendDetailValue(detailsBody, "score", data.score || match.score || scoreText(match), 0);
        ["events","lineups","statistics","stats","referee","round","stage","attendance","goals","cards","substitutions"].forEach(function(key) {
          if (data[key] !== undefined) appendDetailValue(detailsBody, key, data[key], 0);
        });
        if (detailsBody.children.length === 0) detailsBody.appendChild(el("p", "", "لا تتوفر تفاصيل إضافية لهذه المباراة حالياً."));
      } catch (error) {
        clear(detailsBody);
        appendDetailValue(detailsBody, "league", leagueName(match), 0);
        appendDetailValue(detailsBody, "status", statusLabel(match), 0);
        appendDetailValue(detailsBody, "score", scoreText(match), 0);
        detailsBody.appendChild(el("p", "tv-muted", "تعذر تحميل الأحداث والتشكيلات الآن. يمكنك إعادة المحاولة بعد تحديث النتائج."));
      }
    }

    Array.prototype.forEach.call(root.querySelectorAll("[data-match-filter]"), function(button) {
      button.addEventListener("click", function() {
        activeFilter = button.getAttribute("data-match-filter") || "live";
        Array.prototype.forEach.call(root.querySelectorAll("[data-match-filter]"), function(item) {
          item.setAttribute("aria-pressed", String(item === button));
        });
        renderMatches();
      });
    });
    Array.prototype.forEach.call(root.querySelectorAll("[data-match-sport]"), function(button) {
      button.addEventListener("click", function() {
        var next = button.getAttribute("data-match-sport");
        if (["football","basketball","cricket","tennis"].indexOf(next) < 0 || next === activeSport) return;
        activeSport = next; matches = []; activeFilter = "live";
        root.querySelectorAll("[data-match-sport]").forEach(function(item) { item.setAttribute("aria-pressed", String(item === button)); });
        root.querySelectorAll("[data-match-filter]").forEach(function(item) { item.setAttribute("aria-pressed", String(item.getAttribute("data-match-filter") === "live")); });
        if (details) details.hidden = true;
        try { var cachedSport = JSON.parse(localStorage.getItem(cacheKey()) || "{}"); if (Array.isArray(cachedSport.matches)) { matches = cachedSport.matches; renderMatches(); setStatus("نعرض آخر بيانات "+sportLabel()+" المحفوظة، جارٍ التحديث..."); } else { renderMatches(); setStatus("جارٍ تحميل "+sportLabel()+"..."); } } catch(e) { renderMatches(); }
        loadMatches(true);
      });
    });
    if (search) search.addEventListener("input", renderMatches);
    if (refresh) refresh.addEventListener("click", function() { loadMatches(true); });
    var closeDetails = document.getElementById("tv-match-details-close");
    if (closeDetails) closeDetails.addEventListener("click", function() { details.hidden = true; });
    window.NAKAA_TV_MATCHES = { refresh: function() { loadMatches(false); } };
    try {
      var cached = JSON.parse(localStorage.getItem(cacheKey()) || "{}");
      if (Array.isArray(cached.matches)) { matches = cached.matches; renderMatches(); setStatus("نعرض آخر نتائج محفوظة، جارٍ التحقق من التحديث..."); }
    } catch (cacheError) {}
    loadMatches(false);
    timer = window.setInterval(function() {
      if (!document.hidden && !root.hidden) loadMatches(false);
    }, 60000);
  }

  function setupApplicationSettings() {
    var panel=document.getElementById("tv-settings-panel");
    var open=document.getElementById("tv-settings-open");
    var close=document.getElementById("tv-settings-close");
    var status=document.getElementById("tv-settings-status");
    if(!panel || !open) return;
    function showStatus(message){if(status)status.textContent=message||"";}
    var update=document.getElementById("tv-settings-update");
    function setUpdateBusy(busy){
      if(!update)return;
      update.disabled=!!busy;
      update.textContent=busy?"⏳ جارٍ فحص ملفات الواجهة...":"⬇ تحديث ملفات الواجهة";
      update.setAttribute("aria-busy",String(!!busy));
    }
    open.addEventListener("click",function(){panel.hidden=false;panel.scrollIntoView({behavior:"smooth",block:"start"});});
    if(close)close.addEventListener("click",function(){panel.hidden=true;});
    if(update)update.addEventListener("click",function(){
      if(update.disabled)return;
      setUpdateBusy(true);
      showStatus("بدأ فحص ملفات الواجهة. يرجى الانتظار...");
      try {
        if(window.AndroidApp && typeof window.AndroidApp.checkForUpdates==="function") {
          window.AndroidApp.checkForUpdates();
          if(window.__nakaUpdateTimer)window.clearTimeout(window.__nakaUpdateTimer);
          window.__nakaUpdateTimer=window.setTimeout(function(){
            setUpdateBusy(false);
            showStatus("استغرق فحص التحديث وقتاً طويلاً. تحقق من الإنترنت ثم أعد المحاولة.");
          },150000);
        } else {
          setUpdateBusy(false);
          showStatus("هذه العملية متاحة من نسخة Android المثبتة فقط.");
        }
      } catch(error) {
        if(window.__nakaUpdateTimer)window.clearTimeout(window.__nakaUpdateTimer);
        window.__nakaUpdateTimer=null;
        setUpdateBusy(false);
        showStatus("تعذر بدء التحديث: "+(error&&error.message?error.message:"خطأ غير معروف"));
      }
    });
    var apkUpdate=document.getElementById("tv-settings-apk-update");
    if(apkUpdate)apkUpdate.addEventListener("click",function(){
      showStatus("جارٍ فتح صفحة الإصدارات الرسمية...");
      if(window.AndroidApp&&typeof window.AndroidApp.openLatestRelease==="function"){
        window.AndroidApp.openLatestRelease();
      }else{
        window.location.href="https://github.com/nekaaislam2525-tech/NAKAA-MOHAMMED-TV/releases/latest";
      }
    });
    var contact=document.getElementById("tv-settings-contact");
    if(contact)contact.addEventListener("click",function(){
      if(window.AndroidApp && typeof window.AndroidApp.openDeveloperContact==="function") {
        window.AndroidApp.openDeveloperContact();
      } else {
        var details = "معلومات المطور\\n\\nالاسم: إسلام نكاع\\nالمدينة: قسنطينة\\nالهاتف: 0667151032\\nالبريد الإلكتروني: nekaaislam2525@gmail.com";
        if (window.confirm(details + "\\n\\nاتصال بالمطور؟")) {
          window.location.href = "tel:0667151032";
        } else if (window.confirm("هل تريد إرسال بريد إلكتروني إلى المطور؟")) {
          window.location.href = "mailto:nekaaislam2525@gmail.com";
        }
      }
    });
    var facebook=document.getElementById("tv-settings-facebook");
    if(facebook)facebook.addEventListener("click",function(){
      if(window.AndroidApp && typeof window.AndroidApp.openFacebookPage==="function") {
        window.AndroidApp.openFacebookPage();
      } else {
        window.open("https://www.facebook.com/share/14yV3EzyqFg/","_blank");
      }
    });
    var tutorial=document.getElementById("tv-settings-tutorial");
    if(tutorial)tutorial.addEventListener("click",function(){
      showStatus("رابط الفيديو التوضيحي لم يُضف بعد. أرسل رابط الفيديو لنربطه هنا.");
    });
    var developer=document.getElementById("tv-settings-developer");
    var developerPanel=document.getElementById("tv-developer-panel");
    var developerClose=document.getElementById("tv-developer-close");
    if(developer)developer.addEventListener("click",function(){if(window.AndroidApp && typeof window.AndroidApp.openDeveloperAccess==="function") window.AndroidApp.openDeveloperAccess(); else showStatus("PIN المطوّر متاح داخل تطبيق Android فقط.");});
    if(developerClose)developerClose.addEventListener("click",function(){if(developerPanel)developerPanel.hidden=true;});
    var lock=document.getElementById("tv-settings-lock");
    if(lock)lock.addEventListener("click",function(){
      if(window.AndroidApp && typeof window.AndroidApp.openLockSettings==="function") window.AndroidApp.openLockSettings();
      else showStatus("إعدادات الحماية متاحة في تطبيق Android.");
    });
  }

  addAccountSection(document.querySelector("main"));
  setupOnDemandView();
  setupApplicationSettings();
  setupMatchCenter();
  addAdminSection(document.querySelector("main"));
  setupPersonalAds();
  setupSmartAssistant(document.querySelector("main"));
  setupMainNavigation(document.querySelector("main"));
  window.NAKAA_TV_UI = {
    setAppVersion: function (version) { var badge=document.getElementById("tv-app-version"); if(badge) badge.textContent="الإصدار "+(version||"غير معروف"); },
    setUpdateNotice: function (available, latest, installed, requiresReinstall) {
      var notice = document.getElementById("tv-update-notice");
      var message = document.getElementById("tv-update-notice-text");
      if (!notice || !message) return;
      notice.hidden = !available;
      if (available) {
        message.textContent = "يتوفر إصدار APK رسمي جديد، الإصدار " + latest +
          ". إصدار التطبيق المثبت " + installed +
          ". افتح الإعدادات واضغط «تنزيل إصدار APK الرسمي»." +
          (requiresReinstall ? " هذه أول نسخة بمفتاح توقيع جديد؛ أزل النسخة القديمة قبل التثبيت، وقد تفقد البيانات المحفوظة محلياً." : "");
      } else {
        message.textContent = "";
      }
    },
    setUpdateStatus: function(message) {
      if(window.__nakaUpdateTimer){window.clearTimeout(window.__nakaUpdateTimer);window.__nakaUpdateTimer=null;}
      var status = document.getElementById("tv-settings-status");
      var button = document.getElementById("tv-settings-update");
      if(status) status.textContent = message || "";
      if(button) {
        button.disabled = false;
        button.removeAttribute("aria-busy");
        button.textContent = "⬇ تحديث ملفات الواجهة";
      }
    },
    renderCatalog: renderCatalog,
    renderAccount: renderAccount,
    showDeveloperPanel: function () { var panel=document.getElementById("tv-developer-panel"); if(panel){panel.hidden=false;panel.scrollIntoView({behavior:"smooth",block:"center"});} },
  };
  if(window.AndroidApp && typeof window.AndroidApp.getAppVersion==="function") { try { window.NAKAA_TV_UI.setAppVersion(window.AndroidApp.getAppVersion()); } catch(versionError) {} }
  if(window.AndroidApp && typeof window.AndroidApp.checkAppVersion==="function") window.AndroidApp.checkAppVersion();
  refreshSessionAndCatalog();
})();
