import { computed, shallowRef } from 'vue'
import { call } from './api.js'

const key = 'aero-terminal-session-v1'

function restore() {
  try {
    const value = JSON.parse(sessionStorage.getItem(key))
    if (typeof value?.token === 'string' && value.token && value.user?.userId != null && Array.isArray(value.user.roles)) return value
  } catch {}
  return null
}

const current = shallowRef(restore())
export const identity = computed(() => current.value?.user ?? null)

export async function signIn(empNo, password) {
  const { token, ...user } = await call('/auth/login', '', 'POST', { empNo, password })
  const next = { user, token }
  sessionStorage.setItem(key, JSON.stringify(next))
  current.value = next
}

export function signOut() {
  sessionStorage.removeItem(key)
  current.value = null
}

// Keep async operations tied to the identity that mounted the module.
export function useModuleSession() {
  const session = current.value
  return { user: computed(() => session?.user), token: computed(() => session?.token || '') }
}
