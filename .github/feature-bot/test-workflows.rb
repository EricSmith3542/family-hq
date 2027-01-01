# Checks which jobs can reach a secret or write to GitHub: test-workflows.rb FOLDER
require 'yaml'

folder = ARGV.fetch(0)
$problems = []
def expect(ok, message)
  $problems << message unless ok
end

bot = YAML.load_file("#{folder}/feature-request.yml")
tests = YAML.load_file("#{folder}/tests.yml")
jobs = bot['jobs']

# Anything that hands out a secret, by any name.
secret = /\bsecrets\b/
# Commands that run code from the repository, or from the packages it uses.
project_code = /gradlew|\bnpm\b|\bnpx\b|\bnode\b|\bdocker\b/

expect(bot['permissions'] == {}, 'The bot must start with no permissions.')
[bot, tests].each do |workflow|
  expect(workflow['env'].to_s !~ secret, 'A secret must not be set for a whole workflow.')
end
expect(tests.to_s !~ secret, 'The tests must not use a secret.')
expect(tests['permissions'] == { 'contents' => 'read' }, 'The tests must only read.')

# The limit job may only ask whether a secret is there. It sees none that is saved correctly.
asks = "${{ secrets.CLAUDE_CODE_OAUTH_TOKEN != '' || secrets.ANTHROPIC_API_KEY != '' }}"
with_secret = jobs.select { |name, job| (name == 'limit' ? job.to_s.sub(asks, '') : job.to_s) =~ secret }.keys
expect(with_secret == %w[plan build], "Only plan and build may use a secret, not: #{with_secret}")
can_write = jobs.select { |_, job| job['permissions'].to_s.include?('write') }.keys
expect(can_write == %w[publish], "Only publish may write to GitHub, not: #{can_write}")

(with_secret + can_write).uniq.each do |name|
  jobs[name]['steps'].each do |step|
    expect(step['run'].to_s !~ project_code, "#{name} must not run project code: #{step['run']}")
    expect(step['uses'].to_s !~ %r{\A\./}, "#{name} must not use an action from the repository.")
    next unless step['env'].to_s =~ secret
    expect(step['run'].to_s.include?('.github/feature-bot/run-claude.sh'), "#{name} gives a secret to: #{step['name']}")
  end
end

# Nothing that costs money starts unless check-limit.sh let the run go on.
limit = jobs['limit'] || {}
expect(limit['permissions'] == { 'actions' => 'read', 'contents' => 'read' }, 'The limit job must only read.')
expect(limit['steps'].to_a.any? { |step| step['run'] == '.github/feature-bot/check-limit.sh' }, 'The limit job must check the limit.')
expect(([limit] + limit['steps'].to_a).none? { |part| part.key?('if') || part.key?('continue-on-error') },
       'The limit job must not skip its check, or ignore that it failed.')
expect(limit['steps'].to_a.none? { |step| step['run'].to_s =~ project_code }, 'The limit job must not run project code.')
first_on_main = "github.ref == 'refs/heads/main' && github.run_attempt == '1'"
can_list = jobs.select { |_, job| job['permissions'].to_s =~ /actions|-all/ }.keys
expect(can_list == %w[limit], "Only limit may read the list of runs, not: #{can_list}")
with_secret.each do |name|
  job = jobs[name]
  expect(Array(job['needs']).include?('limit'), "#{name} uses a secret, so it must need the limit job.")
  # Without always() and similar, a job starts only if the jobs it needs worked.
  expect(job['if'].to_s.start_with?(first_on_main) && job['if'] !~ /\|\||always|failure|cancelled/,
         "#{name} uses a secret, so it must start only once, on main, after the limit job.")
  # GitHub gives the secrets in this environment only to runs on main.
  expect(job['environment'] == { 'name' => 'feature-bot', 'deployment' => false }, "#{name} uses a secret, so it must name the environment.")
  job['steps'].each do |step|
    next unless step['env'].to_s =~ secret
    expect(step['env']['BUDGET'].to_s =~ /\A[1-9]\d?\z/, "#{name} must limit what one run may use.")
  end
end
in_environment = jobs.select { |_, job| job.key?('environment') }.keys
expect(in_environment == with_secret, "Only jobs that use a secret may name an environment, not: #{in_environment - with_secret}")
can_write.each do |name|
  expect(jobs[name]['if'].to_s.include?("&& #{first_on_main} &&") && jobs[name]['if'] !~ /\|\|/, "#{name} can write, so it must start only once, on main.")
end
limit_env = limit['steps'].to_a.map { |step| step['env'].to_h }.reduce({}, :merge)
expect(limit_env['SECRET_FOR_ALL'] == asks, 'The limit job must look for a secret in the wrong place.')
# check-limit.sh leaves these two out when it looks for jobs that may have cost money.
script = File.read("#{__dir__}/check-limit.sh")
expect(script.include?('/environments/feature-bot$1'), 'check-limit.sh must look at the same environment.')
%w[limit report].each do |id|
  expect(script.include?(%(.name == "#{jobs.dig(id, 'name')}")), "check-limit.sh must know the name of the #{id} job.")
end
failure = jobs['report'].to_s
%w[limit plan build publish].each do |id|
  expect(failure.include?("needs.#{id}.outputs.failure"), "report must say why #{id} failed.")
end

check = jobs['check'] || {}
expect(check['steps'].to_a.any? { |step| step['run'].to_s =~ project_code }, 'The check job must run the checks.')
expect(check['permissions'] == { 'contents' => 'read' }, 'The check job must only read.')
expect(check['environment'].nil?, 'The check job must not use an environment, which can hold secrets.')
expect(check.to_s !~ /\bgithub\.token\b/, 'The check job must not use the GitHub token.')

jobs.each do |name, job|
  job['steps'].each do |step|
    next unless step['uses'].to_s.start_with?('actions/checkout@') && name != 'publish'
    expect(step.dig('with', 'persist-credentials') == false, "#{name} must not keep the GitHub token.")
  end
end

# Caches saved by a run on main are used by later test runs.
expect(bot['cache-mode'] == 'none', 'The bot must have no access to caches.')
jobs.each do |name, job|
  expect(job.fetch('cache-mode', 'none') == 'none', "#{name} must have no access to caches.")
  job['steps'].each do |step|
    uses_cache = step['uses'].to_s.start_with?('actions/cache') ||
      step['with'].to_h.any? { |key, value| key.include?('cache') && value.to_s != 'false' }
    expect(!uses_cache, "#{name} must not use a cache: #{step['uses']}")
  end
end
# Caches from a pull request stay with it, so the tests may use them. Other events differ.
expect(tests[true].keys == %w[pull_request push] && tests[true]['push'] == { 'branches' => ['main'] },
       'Check who can read the caches before the tests run on other events.')
expect(([tests] + tests['jobs'].values).none? { |part| part['cache-mode'].to_s.include?('write') },
       'The tests must not ask for more access to caches than GitHub gives them.')

# GitHub prints `env` and scripts in the log, so the request never goes through them.
def texts(part)
  case part
  when Hash then part.flat_map { |key, value| [key.to_s] + texts(value) }
  when Array then part.flat_map { |value| texts(value) }
  else [part.to_s]
  end
end
allowed = /\binputs\.(request_id|skip_questions)\b/
(texts(bot.reject { |key, _| key == true })).each do |text|
  # An `if` needs no ${{ }}, so everything is checked, not only what is inside it.
  reads = text.gsub(allowed, '') =~ /\binputs\b|github\s*(\.\s*event\b|\.\s*\*|\[|\))|event_path/i
  expect(!reads, "Here, only write-prompt.sh may read the request: #{text[0, 80]}")
end
reads_request = jobs.select { |_, job| job.to_s.include?('write-prompt.sh') }.keys
expect(reads_request == %w[plan build], "Only plan and build may read the request, not: #{reads_request}")
# GitHub prints the inputs of a workflow that another one calls.
expect(jobs.values.none? { |job| job.key?('uses') }, 'No job may call another workflow.')
expect(bot[true].keys == %w[workflow_dispatch], 'Only a person or the app may start the bot.')
expect(bot.to_s !~ /ACTIONS_(STEP|RUNNER)_DEBUG/, 'The bot must not turn on debug logging, which shows the request.')

# Anyone can download these.
expect((1..7).cover?(bot['env']['KEEP_DAYS']), 'KEEP_DAYS must be from 1 to 7.')
jobs.each do |name, job|
  job['steps'].select { |step| step['uses'].to_s.start_with?('actions/upload-') }.each do |step|
    expect(step.dig('with', 'retention-days') == '${{ env.KEEP_DAYS }}', "#{name} must keep what it uploads for KEEP_DAYS.")
  end
end
plan_download = jobs['report']['steps'].find { |step| step['uses'].to_s.start_with?('actions/download-artifact@') } || {}
expect(plan_download['continue-on-error'] == true, 'report must work without the plan, which may have expired.')
{ 'publish' => jobs['publish'], 'report' => jobs['report'] }.each do |name, job|
  id = job['steps'].find { |step| step['uses'].to_s.start_with?('actions/download-artifact@') }.to_h['id']
  expect(id && job.to_s.include?("steps.#{id}.outcome == 'failure' && 'expired'"), "#{name} must say that a file expired.")
end

# GitHub reads commands in a log, so text that Claude wrote stays out of it.
expect(jobs['report'].to_s !~ /\btee\b/, 'report must not show the result in the log.')

# The results in the pull request come from GitHub's record of each step.
results = %w[server web browser]
expect(check['outputs'] == results.to_h { |id| [id, "${{ steps.#{id}.outcome }}"] }, 'The results must be step outcomes.')
publish = jobs['publish']['steps'].map { |step| step['env'] }.compact.first || {}
results.each do |id|
  expect(publish["#{id.upcase}_CHECK"].to_s.include?("needs.check.outputs.#{id}"), "publish must use the #{id} result of the check job.")
end

warn($problems)
exit($problems.empty?)
