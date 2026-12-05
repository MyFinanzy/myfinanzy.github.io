-- Minhas Finanças 2.3: caixa segura para notificações Android
-- Execute uma única vez no SQL Editor do SEU projeto Supabase.
create table if not exists public.bank_notification_transactions (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  notification_key text not null,
  transaction_date date not null,
  description text not null,
  amount numeric(14,2) not null check (amount > 0),
  transaction_type text not null check (transaction_type in ('entrada','saida')),
  source_app text,
  imported_at timestamptz,
  created_at timestamptz not null default now(),
  unique(user_id, notification_key)
);
alter table public.bank_notification_transactions enable row level security;
drop policy if exists "Users can read own bank notifications" on public.bank_notification_transactions;
create policy "Users can read own bank notifications" on public.bank_notification_transactions for select to authenticated using (auth.uid() = user_id);
drop policy if exists "Users can insert own bank notifications" on public.bank_notification_transactions;
create policy "Users can insert own bank notifications" on public.bank_notification_transactions for insert to authenticated with check (auth.uid() = user_id);
drop policy if exists "Users can update own bank notifications" on public.bank_notification_transactions;
create policy "Users can update own bank notifications" on public.bank_notification_transactions for update to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);
grant select, insert, update on public.bank_notification_transactions to authenticated;
