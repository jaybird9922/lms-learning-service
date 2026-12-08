<script>
  import { fly, slide } from 'svelte/transition'
  import Icon from './Icon.svelte'

  // App-wide, static inventory of every designed endpoint (64, per the Phase 1 design) — cross-checked
  // against each service's own NotImplementedFilter.IMPLEMENTED set / ImplementedByFilter (the actual
  // source of truth each backend enforces), not just whatever API calls happen to fire on the current
  // page. Unlike Shell's per-route "Not Implemented" banner (which only shows what the current page
  // just called and resets on navigation), this stays constant across the whole app until updated.
  //
  // To keep this in sync: when an endpoint is implemented for every role, flip its `implemented` flag
  // to true and drop its `note` here, and move it in the matching service's NotImplementedFilter too.
  // When every endpoint for a service is done, replace that service's NotImplementedFilter with an
  // ImplementedByFilter (see schedule-service/payment-service/user-service for the pattern).
  function eps(...lines) {
    return lines.map((l) => {
      const [method, ...rest] = l.split(' ')
      return { method, path: rest.join(' '), implemented: true }
    })
  }

  const SERVICES = [
    { owner: 'Victoria Achom', service: 'schedule-service', endpoints: eps(
      'GET /api/schedule/month', 'GET /api/schedule/sessions',
      'PUT /api/schedule/sessions/by-course/{courseId}', 'DELETE /api/schedule/sessions/by-course/{courseId}',
      'GET /api/schedule/term', 'GET /api/schedule/terms', 'GET /api/schedule/today', 'GET /api/schedule/week',
    ) },
    { owner: 'Victoria Achom', service: 'payment-service', endpoints: eps(
      'GET /api/payments/billing', 'GET /api/payments/history', 'GET /api/payments/invoices/{id}/details',
      'GET /api/payments/methods', 'POST /api/payments/pay', 'GET /api/payments/summary', 'GET /api/payments/upcoming',
    ) },
    { owner: 'David Coulter', service: 'user-service', endpoints: eps(
      'GET /api/users/admin/users', 'POST /api/users/admin/users', 'PUT /api/users/admin/users/{id}',
      'DELETE /api/users/admin/users/{id}', 'POST /api/users/admin/users/{id}/activate',
      'POST /api/users/admin/users/{id}/avatar', 'POST /api/users/admin/users/{id}/suspend',
      'GET /api/users/avatar/{username}', 'GET /api/users/directory', 'GET /api/users/me',
      'GET /api/users/profile', 'PUT /api/users/profile', 'PUT /api/users/profile/avatar', 'GET /api/users/teachers',
    ) },
    { owner: 'Renae Nicole Weiss', service: 'enrollment-service', endpoints: eps(
      'GET /api/enrollment/classes', 'GET /api/enrollment/courses', 'DELETE /api/enrollment/drop/{courseId}',
      'POST /api/enrollment/enroll/{courseId}', 'GET /api/enrollment/grade-levels', 'GET /api/enrollment/my-classes',
      'GET /api/enrollment/roster', 'GET /api/enrollment/state', 'GET /api/enrollment/subjects',
      'POST /api/enrollment/subjects', 'PUT /api/enrollment/subjects/{id}', 'DELETE /api/enrollment/subjects/{id}',
    ) },
    { owner: 'Sanjay Chaudhuri', service: 'dashboard-service', endpoints: eps(
      'GET /api/dashboard/analytics', 'GET /api/dashboard/today',
    ) },
    { owner: 'Sai Sudha Piratla', service: 'assessment-service', endpoints: [
      { method: 'GET', path: '/api/assessment/list', implemented: false },
      { method: 'GET', path: '/api/assessment/performance', implemented: false },
      { method: 'GET', path: '/api/assessment/submissions', implemented: false },
      { method: 'GET', path: '/api/assessment/submissions/{attemptId}', implemented: false },
      { method: 'POST', path: '/api/assessment/submissions/{attemptId}/grade', implemented: false },
      { method: 'GET', path: '/api/assessment/summary', implemented: true, note: 'admin only' },
      { method: 'POST', path: '/api/assessment/teacher/assessments', implemented: false },
      { method: 'GET', path: '/api/assessment/teacher/assessments/{id}', implemented: false },
      { method: 'PUT', path: '/api/assessment/teacher/assessments/{id}', implemented: false },
      { method: 'DELETE', path: '/api/assessment/teacher/assessments/{id}', implemented: false },
      { method: 'GET', path: '/api/assessment/{id}', implemented: false },
      { method: 'PUT', path: '/api/assessment/{id}/answers', implemented: false },
      { method: 'POST', path: '/api/assessment/{id}/assignment', implemented: false },
      { method: 'GET', path: '/api/assessment/{id}/questions', implemented: false },
      { method: 'GET', path: '/api/assessment/{id}/review', implemented: false },
      { method: 'POST', path: '/api/assessment/{id}/start', implemented: false },
      { method: 'POST', path: '/api/assessment/{id}/submit', implemented: false },
    ] },
    { owner: 'Jay Bruhn Schraml', service: 'learning-service', endpoints: eps(
      'GET /api/learning/classes', 'GET /api/learning/overview',
      'PUT /api/learning/plan/items/{id}', 'GET /api/learning/plan/{courseId}',
    ) },
  ]

  const firstName = (name) => name.split(' ')[0]

  const notImplGroups = $derived(
    SERVICES.map((s) => ({ ...s, items: s.endpoints.filter((e) => !e.implemented) })).filter((g) => g.items.length > 0),
  )
  const implGroups = $derived(
    SERVICES.map((s) => ({ ...s, items: s.endpoints.filter((e) => e.implemented) })).filter((g) => g.items.length > 0),
  )
  const notImplTotal = $derived(notImplGroups.reduce((n, g) => n + g.items.length, 0))
  const implTotal = $derived(implGroups.reduce((n, g) => n + g.items.length, 0))

  let open = $state(false)
  let activeTab = $state('not-implemented')   // 'not-implemented' | 'implemented'
  let expanded = $state(Object.fromEntries(SERVICES.map((s) => [s.service, false])))
  const visibleGroups = $derived(activeTab === 'not-implemented' ? notImplGroups : implGroups)
  const allExpanded = $derived(visibleGroups.length > 0 && visibleGroups.every((g) => expanded[g.service]))

  function toggleAll() {
    const next = !allExpanded
    for (const g of visibleGroups) expanded[g.service] = next
  }
</script>

{#if notImplTotal > 0}
  <button class="notch" class:open onclick={() => (open = !open)} aria-expanded={open} aria-label="API implementation status">
    <span class="chevron">{open ? '›' : '‹'}</span>
    <span class="divider"></span>
    <span class="count">{notImplTotal}</span>
    <span class="nub"></span>
  </button>

  {#if open}
    <div class="scrim" onclick={() => (open = false)}></div>
    <aside class="panel" transition:fly={{ x: 360, duration: 180 }} role="dialog" aria-label="API implementation status">
      <div class="panel-head">
        <div class="tabs">
          <button class="tab" class:active={activeTab === 'not-implemented'} onclick={() => (activeTab = 'not-implemented')}>
            <Icon name="x" size={14} />
            Not Implemented <span class="tab-count">{notImplTotal}</span>
          </button>
          <button class="tab" class:active={activeTab === 'implemented'} onclick={() => (activeTab = 'implemented')}>
            <Icon name="check" size={14} />
            Implemented <span class="tab-count">{implTotal}</span>
          </button>
        </div>
        <button class="close" onclick={() => (open = false)} aria-label="close"><Icon name="x" size={16} /></button>
      </div>

      <div class="toolbar">
        <span class="sub">of 64 designed endpoints, by owner</span>
        <div class="toolbar-actions">
          <button class="link-btn" onclick={toggleAll}>
            <Icon name={allExpanded ? 'chevron-up' : 'chevron-down'} size={13} />
            {allExpanded ? 'Collapse All' : 'Expand All'}
          </button>
        </div>
      </div>

      <div class="panel-body">
        {#each visibleGroups as g (g.service)}
          <div class="group">
            <button class="group-head" onclick={() => (expanded[g.service] = !expanded[g.service])} aria-expanded={!!expanded[g.service]}>
              <span class="chev"><Icon name={expanded[g.service] ? 'chevron-down' : 'chevron-right'} size={13} /></span>
              <span class="box-ico"><Icon name="box" size={14} /></span>
              <span class="svc">{g.service}</span>
              <span class="owner">{firstName(g.owner)}</span>
              <span class="group-count">{g.items.length}</span>
            </button>
            {#if expanded[g.service]}
              <ul transition:slide={{ duration: 150 }}>
                {#each g.items as it (it.method + it.path)}
                  <li>
                    <span class="method m-{it.method.toLowerCase()}">{it.method}</span>
                    <span class="path">{it.path}</span>
                    {#if it.note}<span class="note">{it.note}</span>{/if}
                  </li>
                {/each}
              </ul>
            {/if}
          </div>
        {/each}
      </div>
    </aside>
  {/if}
{/if}

<style>
  .notch {
    position: fixed; top: 76px; right: 20px; z-index: 45;
    display: flex; align-items: center; gap: 0.55rem;
    padding: 0.5rem 1.1rem 0.5rem 1rem;
    background: #fff; border: 2px solid #6366f1; border-radius: 999px;
    box-shadow: 0 4px 14px rgba(99, 102, 241, 0.28), 0 2px 6px rgba(15, 23, 42, 0.08);
    cursor: pointer; overflow: visible;
  }
  .notch:hover { background: #f5f5ff; }
  .notch.open { background: #eef2ff; }
  .chevron { font-size: 1.15rem; line-height: 1; color: #6366f1; font-weight: 700; }
  .divider { width: 1px; align-self: stretch; background: #c7d2fe; }
  .count {
    background: #e0e7ff; color: #4338ca; border-radius: 999px; font-weight: 800;
    padding: 0.2rem 0.75rem; font-size: 0.85rem; line-height: 1.2;
  }
  .nub {
    position: absolute; right: -14px; top: 50%; transform: translateY(-50%);
    width: 7px; height: 55%; background: #6366f1; border-radius: 4px;
  }

  .scrim { position: fixed; inset: 0; background: rgba(15, 23, 42, 0.25); z-index: 46; }

  .panel {
    position: fixed; top: 0; right: 0; height: 100vh; width: min(420px, 92vw); z-index: 47;
    background: #fff; box-shadow: -8px 0 32px rgba(15, 30, 61, 0.18);
    display: flex; flex-direction: column; overflow: hidden;
  }
  .panel-head {
    display: flex; align-items: center; justify-content: space-between; gap: 0.5rem;
    padding: 0.85rem 1rem; border-bottom: 1px solid var(--border); background: #fff;
  }
  .tabs { display: flex; gap: 0.5rem; }
  .tab {
    display: flex; align-items: center; gap: 0.4rem;
    background: #f1f5f9; border: none; border-radius: 999px; padding: 0.5rem 0.9rem;
    font-weight: 700; font-size: 0.86rem; color: var(--text); cursor: pointer;
  }
  .tab.active { background: #4f46e5; color: #fff; }
  .tab-count {
    background: #e2e8f0; color: var(--text); border-radius: 999px; padding: 0.05rem 0.5rem;
    font-size: 0.78rem; font-weight: 800;
  }
  .tab.active .tab-count { background: rgba(255, 255, 255, 0.25); color: #fff; }
  .close { background: none; border: none; color: var(--text-2); cursor: pointer; line-height: 1; padding: 0.3rem; }

  .toolbar {
    display: flex; align-items: center; justify-content: space-between; gap: 0.5rem;
    padding: 0.7rem 1.1rem; border-bottom: 1px solid var(--border);
  }
  .sub { font-size: 0.76rem; color: var(--text-2); }
  .toolbar-actions { display: flex; gap: 1rem; }
  .link-btn {
    display: flex; align-items: center; gap: 0.25rem;
    background: none; border: none; color: #4f46e5; font-size: 0.78rem; font-weight: 700; cursor: pointer; padding: 0;
  }
  .link-btn:hover { text-decoration: underline; }

  .panel-body { flex: 1; overflow-y: auto; padding: 0.25rem 1.1rem 1.5rem; }
  .group { border-bottom: 1px solid var(--border); }
  .group:last-child { border-bottom: none; }
  .group-head {
    width: 100%; display: flex; align-items: center; gap: 0.5rem; padding: 0.75rem 0;
    background: none; border: none; cursor: pointer; text-align: left; font: inherit;
  }
  .chev { color: var(--text-3); display: inline-flex; }
  .box-ico { color: var(--text-2); display: inline-flex; }
  .svc { font-weight: 700; font-size: 0.86rem; }
  .owner { color: #dc2626; font-size: 0.78rem; font-weight: 700; }
  .group-count {
    margin-left: auto; background: #eef2ff; color: #4338ca; border-radius: 999px;
    padding: 0.1rem 0.55rem; font-size: 0.75rem; font-weight: 800;
  }
  ul { list-style: none; margin: 0 0 0.75rem; padding: 0 0 0 1.95rem; display: flex; flex-direction: column; gap: 0.5rem; overflow: hidden; }
  li { display: flex; align-items: baseline; gap: 0.6rem; font-size: 0.82rem; flex-wrap: wrap; }
  .method {
    font-family: ui-monospace, Menlo, monospace; font-size: 0.68rem; font-weight: 700;
    padding: 0.15rem 0.55rem; border-radius: 999px; flex-shrink: 0;
  }
  .m-get { background: #dbeafe; color: #1e40af; }
  .m-post { background: #dcfce7; color: #166534; }
  .m-put { background: #fef3c7; color: #92400e; }
  .m-delete { background: #fee2e2; color: #991b1b; }
  .path { font-family: ui-monospace, Menlo, monospace; font-size: 0.76rem; color: var(--text); word-break: break-all; }
  .note { font-size: 0.68rem; color: var(--text-3); font-style: italic; }
</style>
