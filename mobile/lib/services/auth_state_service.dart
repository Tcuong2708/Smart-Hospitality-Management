import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'hotel_api_client.dart';

const _rememberLoginKey = 'remember_login';
const _sessionRoleKey = 'remembered_session_role';
const _sessionUsernameKey = 'remembered_session_username';
const _sessionUserIdKey = 'remembered_session_user_id';

class AuthState {
  final String role;
  final String username;
  final int? userId;
  final bool isLoggedIn;

  AuthState({
    this.role = 'guest',
    this.username = 'Guest',
    this.userId,
    this.isLoggedIn = false,
  });
}

class AuthStateService extends ChangeNotifier {
  static final AuthStateService _instance = AuthStateService._internal();
  factory AuthStateService() => _instance;
  AuthStateService._internal();

  AuthState _currentAuth = AuthState();

  AuthState get currentAuth => _currentAuth;

  Future<void> login(
    String role,
    String username, {
    int? userId,
    bool rememberMe = false,
  }) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(_rememberLoginKey, rememberMe);
    if (rememberMe) {
      await prefs.setString(_sessionRoleKey, role);
      await prefs.setString(_sessionUsernameKey, username);
      if (userId == null) {
        await prefs.remove(_sessionUserIdKey);
      } else {
        await prefs.setInt(_sessionUserIdKey, userId);
      }
    } else {
      await _clearRememberedSession(prefs);
    }
    _currentAuth = AuthState(
      role: role,
      username: username,
      userId: userId,
      isLoggedIn: true,
    );
    notifyListeners();
  }

  Future<void> restoreRememberedSession() async {
    final prefs = await SharedPreferences.getInstance();
    if (!(prefs.getBool(_rememberLoginKey) ?? false)) {
      await HotelApiClient.instance.clearAccessToken();
      return;
    }
    if (!await HotelApiClient.instance.hasAccessToken()) {
      await _clearRememberedSession(prefs);
      return;
    }

    final role = prefs.getString(_sessionRoleKey);
    final username = prefs.getString(_sessionUsernameKey);
    if (role == null || username == null) {
      await _clearRememberedSession(prefs);
      await HotelApiClient.instance.clearAccessToken();
      return;
    }
    _currentAuth = AuthState(
      role: role,
      username: username,
      userId: prefs.getInt(_sessionUserIdKey),
      isLoggedIn: true,
    );
    notifyListeners();
  }

  Future<void> logout() async {
    await HotelApiClient.instance.clearAccessToken();
    final prefs = await SharedPreferences.getInstance();
    await _clearRememberedSession(prefs);
    _currentAuth = AuthState(); // Reset to Guest
    notifyListeners();
  }

  Future<void> _clearRememberedSession(SharedPreferences prefs) async {
    await prefs.setBool(_rememberLoginKey, false);
    await prefs.remove(_sessionRoleKey);
    await prefs.remove(_sessionUsernameKey);
    await prefs.remove(_sessionUserIdKey);
  }
}
