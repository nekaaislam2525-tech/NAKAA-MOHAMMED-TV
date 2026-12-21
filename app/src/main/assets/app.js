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
      ? "أدخل بياناتك للمتابعة."
      : "المصادقة غير مفعّلة؛ يلزم توفير إعداد Supabase.";
    box.appendChild(
      el("p", "tv-offline", statusText),
    );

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
            : "تم إرسال طلب إنشاء الحساب. تحقق من بريدك إذا طُلب ذلك.";
        refreshSessionAndCatalog();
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
    }

    definitions.forEach(function (definition) {
      var tab = el("button", "", definition[1]);
      tab.type = "button";
      tab.setAttribute("role", "tab");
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
        "tv-offline",
        "واجهة عرض غير متصلة؛ لا تُحمّل أو تعدّل بيانات tv_profiles.",
      ),
    );

    panels.subscriptions.appendChild(
      el("h3", "", "الاشتراكات"),
    );
    panels.subscriptions.appendChild(el("div", "", ""));
    panels.subscriptions.lastChild.id = "tv-subscription-list";
    panels.subscriptions.appendChild(
      el(
        "p",
        "tv-offline",
        "واجهة غير متصلة؛ لا يمكن إنشاء اشتراك أو تغييره.",
      ),
    );

    panels.history.appendChild(
      el("h3", "", "سجل المشاهدة"),
    );
    panels.history.appendChild(el("div", "", ""));
    panels.history.lastChild.id = "tv-watch-history-list";
    panels.profile.appendChild(el("button", "tv-logout", "تسجيل الخروج"));
    panels.profile.lastChild.type = "button";
    panels.profile.lastChild.addEventListener("click", function () {
      if (typeof window.AndroidSupabase !== "object") return;
      window.AndroidSupabase.signOut();
      updateAccountStatus();
      panels.profile.querySelectorAll(".tv-profile-row").forEach(function (row) {
        row.textContent = row.id === "tv-profile-name" ? "الاسم الظاهر: —" : "رقم الهاتف: —";
      });
      select("login");
    });

    // Keep account access near the top of the screen, immediately after the welcome panel.
    if (main.children.length > 0) {
      main.insertBefore(root, main.children[1] || null);
    } else {
      main.appendChild(root);
    }
    select("login");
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
        category = String(categories[i].name_ar || categories[i].name_fr || "");
        break;
      }
    }
    if (/bein|بي.?إن/.test(name)) return "bein";
    if (/تونسي|تونس|tunisi/.test(name + " " + category)) return "tunisia";
    if (/جزائر|الجزائر|alg[eé]r|tv[1-6]|canal alg[eé]rie/.test(name + " " + category)) return "algeria";
    if (/رياض|sport/.test(category + " " + name)) return "sports";
    return "other";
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
    var plans = activeRows(data.plans, "code");
    var groups = [
      { id: "sports", label: "القنوات الرياضية", icon: "🏆" },
      { id: "algeria", label: "القنوات الجزائرية", icon: "🇩🇿" },
      { id: "tunisia", label: "القنوات التونسية", icon: "🇹🇳" },
      { id: "bein", label: "قنوات beIN SPORTS", icon: "📡" }
    ];
    var filter = document.getElementById("tv-channel-filters");
    if (!filter) {
      filter = el("nav", "tv-channel-filters", "");
      filter.id = "tv-channel-filters";
      channelsView.parentNode.insertBefore(filter, channelsView);
    }
    clear(filter);
    clear(channelsView);
    var channelGroups = { sports: [], algeria: [], tunisia: [], bein: [] };
    channels.forEach(function (channel) {
      var key = classifyChannel(channel, categories);
      if (channelGroups[key]) channelGroups[key].push(channel);
      // beIN channels are sports channels too, but remain separately filterable.
      if (key === "bein") channelGroups.sports.push(channel);
    });
    var status = document.getElementById("tv-channel-status");
    if (!status) {
      status = el("p", "tv-channel-status", "");
      status.id = "tv-channel-status";
      channelsView.parentNode.insertBefore(status, channelsView);
    }
    function showGroup(groupId) {
      Array.prototype.forEach.call(filter.children, function (button) {
        button.setAttribute("aria-pressed", String(button.getAttribute("data-group") === groupId));
      });
      clear(channelsView);
      var rows = channelGroups[groupId] || [];
      if (!rows.length) {
        channelsView.appendChild(el("p", "card tv-empty", groupId === "tunisia" ?
          "لا توجد قنوات تونسية مضافة حالياً." : "لا توجد قنوات في هذا التصنيف حالياً."));
        return;
      }
      rows.forEach(function (channel) {
        var card = el("article", "card tv-channel-card", "");
        card.appendChild(renderLogo(channel));
        card.appendChild(el("h3", "", nameOf(channel) || "قناة"));
        if (channel.description_ar) card.appendChild(el("p", "", channel.description_ar));
        if (channel.is_free) card.appendChild(el("p", "tv-muted", "متاحة مجاناً"));
        var play = el("button", "tv-play-button", "تشغيل القناة");
        play.type = "button";
        play.addEventListener("click", function () {
          status.textContent = "القناة موجودة في القائمة، لكن لا يوجد لها رابط بث موثّق في قاعدة البيانات حتى الآن.";
        });
        card.appendChild(play);
        channelsView.appendChild(card);
      });
    }
    groups.forEach(function (group) {
      var button = el("button", "tv-filter-button", group.icon + " " + group.label);
      button.type = "button";
      button.setAttribute("data-group", group.id);
      button.setAttribute("aria-pressed", "false");
      button.addEventListener("click", function () {
        status.textContent = "";
        showGroup(group.id);
      });
      filter.appendChild(button);
    });
    showGroup("sports");
    var planCards = [];
    plans.forEach(function (plan) {
      var card = el("article", "card", "");
      card.appendChild(el("h3", "", plan.name_ar || plan.code || "خطة"));
      var amount = Number(plan.monthly_price_dzd);
      var price = !isFinite(amount) ? "السعر غير محدد" : amount === 0 ? "مجانية" : String(amount) + " دج / شهر";
      card.appendChild(el("div", "price", price));
      featureLabels(plan.features).forEach(function (feature) { card.appendChild(el("p", "tv-dynamic-features", feature)); });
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
    var historyList = document.getElementById("tv-watch-history-list");
    if (!profileName || !profilePhone || !subscriptionList || !historyList) {
      throw new Error("قسم الحساب غير مهيأ للعرض.");
    }

    var profile = data.profile || {};
    profileName.textContent =
      "الاسم الظاهر: " + (profile.display_name || "—");
    profilePhone.textContent =
      "رقم الهاتف: " + (profile.phone || "—");
    clear(subscriptionList);

    if (!data.subscriptions.length) {
      subscriptionList.appendChild(
        el("p", "tv-profile-row", "لا توجد اشتراكات لعرضها."),
      );
    } else {
    data.subscriptions.forEach(function (subscription) {
      var row = el("div", "tv-profile-row", "");
      row.appendChild(
        el("strong", "", subscription.plan_code || "الخطة"),
      );
      row.appendChild(
        el("p", "", "الحالة: " + (subscription.status || "—")),
      );
      row.appendChild(
        el("p", "", "البداية: " + (subscription.starts_at || "—")),
      );
      row.appendChild(
        el("p", "", "النهاية: " + (subscription.ends_at || "—")),
      );
      subscriptionList.appendChild(row);
    });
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
  }

  function refreshSessionAndCatalog() {
    if (typeof window.AndroidSupabase !== "object") return;
    updateAccountStatus();

    // Public catalog reads are protected by Supabase RLS.
    // Anonymous visitors receive active rows only; admins may receive drafts.
    try {
      var catalog = JSON.parse(
        window.AndroidSupabase.getCatalog(),
      );
      if (catalog.ok) {
        renderCatalog(catalog);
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

    if (!hasVerifiedSession()) return;

    try {
      var account = JSON.parse(
        window.AndroidSupabase.getAccount(),
      );
      if (account.ok) {
        renderAccount(account);
      }
    } catch (error) {
      // Catalog remains available if account data cannot be loaded.
    }
  }

  addAccountSection(document.querySelector("main"));
  window.NAKAA_TV_UI = {
    renderCatalog: renderCatalog,
    renderAccount: renderAccount,
  };
  refreshSessionAndCatalog();
})();
