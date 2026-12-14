package com.phonemod;

/** Phase-2 placeholder: only the state Messages needs. Replaced by the full PhoneUi port in phase 3. */
final class PhoneUi {
	enum Page { HOME, CHAT }
	static Page page = Page.HOME;
	static String chatUuid = "";

	private PhoneUi() {}
}
